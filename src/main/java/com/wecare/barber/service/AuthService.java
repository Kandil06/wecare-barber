package com.wecare.barber.service;

import com.wecare.barber.domain.OwnerId;
import com.wecare.barber.domain.OwnerLocation;
import com.wecare.barber.domain.Role;
import com.wecare.barber.domain.User;
import com.wecare.barber.dto.Dtos.AuthResponse;
import com.wecare.barber.dto.Dtos.ChangePasswordRequest;
import com.wecare.barber.dto.Dtos.LoginRequest;
import com.wecare.barber.dto.Dtos.OwnerRegisterForm;
import com.wecare.barber.dto.Dtos.RegisterRequest;
import com.wecare.barber.dto.Dtos.ResendCodeRequest;
import com.wecare.barber.dto.Dtos.UserResponse;
import com.wecare.barber.dto.Dtos.VerifyLoginRequest;
import com.wecare.barber.repo.UserRepository;
import com.wecare.barber.security.JwtService;
import com.wecare.barber.security.RateLimiter;
import com.wecare.barber.web.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;

@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwt;

    private final TwoFactorService twoFactor;
    private final SignupVerificationService signup;
    private final VerificationService idCheck;
    private final String phonePrefix;

    /** Wrong passwords per account before login is refused for a while (even with the right password). */
    private static final int WRONG_PASSWORD_LIMIT = 10;
    private static final Duration WRONG_PASSWORD_WINDOW = Duration.ofMinutes(15);
    private final RateLimiter rateLimiter;
    /** Checked when no account matches, so a wrong identifier takes as long as a wrong password. */
    private final String dummyHash;

    public AuthService(UserRepository users, PasswordEncoder encoder, JwtService jwt, TwoFactorService twoFactor,
                       SignupVerificationService signup, VerificationService idCheck,
                       @Value("${app.region.phone-prefix:+20}") String phonePrefix,
                       RateLimiter rateLimiter) {
        this.users = users;
        this.encoder = encoder;
        this.jwt = jwt;
        this.twoFactor = twoFactor;
        this.signup = signup;
        this.idCheck = idCheck;
        this.phonePrefix = phonePrefix;
        this.rateLimiter = rateLimiter;
        this.dummyHash = encoder.encode("not-a-real-password-" + System.nanoTime());
    }

    /** Customer sign-up. Barbers / salon owners use {@link #registerOwner}, which also takes their location and ID. */
    @Transactional
    public AuthResponse register(RegisterRequest req) {
        Role role = req.role() == null ? Role.CUSTOMER : req.role();
        if (role == Role.ADMIN || role == Role.MODERATOR) {
            throw ApiException.badRequest("Cannot self-register as " + role);
        }
        if (role == Role.SHOP_OWNER) {
            throw ApiException.badRequest("Barbers sign up with their location and ID. Please update the app.");
        }
        return create(req, role, null, null);
    }

    /**
     * Barber / salon owner sign-up: account details, where they work and their ID, all checked before the email
     * code is sent. The account (with its ID waiting for review) is only created once the code is typed in, and it
     * can't use the owner dashboard until a moderator or admin approves the ID.
     */
    @Transactional
    public AuthResponse registerOwner(OwnerRegisterForm form) {
        RegisterRequest req = form.account();
        OwnerLocation location = new OwnerLocation(req.city().trim(), blankToNull(req.area()), req.address().trim(),
                req.latitude(), req.longitude());
        if ((req.latitude() == null) != (req.longitude() == null)) {
            throw ApiException.badRequest("Send both latitude and longitude, or neither");
        }
        OwnerId id = VerificationService.readId(form.idNumber(), form.front(), form.back());
        return create(req, Role.SHOP_OWNER, location, id);
    }

    private AuthResponse create(RegisterRequest req, Role role, OwnerLocation location, OwnerId id) {
        String email = req.email().trim().toLowerCase();
        boolean chosenUsername = req.username() != null && !req.username().isBlank();
        String normalizedUsername = chosenUsername ? req.username().trim() : freeUsername(email);
        String normalizedPhone = normalizePhone(req.phone());
        if (users.existsByEmailIgnoreCase(email)) {
            throw ApiException.conflict("Email already registered");
        }
        if (chosenUsername && users.existsByUsernameIgnoreCase(normalizedUsername)) {
            throw ApiException.conflict("Username already registered");
        }
        if (normalizedPhone != null && users.existsByPhone(normalizedPhone)) {
            throw ApiException.conflict("Phone already registered");
        }
        String passwordHash = encoder.encode(req.password());
        if (signup.required(email)) {
            // The account is only created once the emailed code is typed in (see registerVerify).
            return signup.begin(email, passwordHash, req.fullName().trim(), normalizedPhone, normalizedUsername, role,
                    location, id);
        }
        User user = users.save(new User(email, passwordHash, req.fullName().trim(), normalizedPhone,
                normalizedUsername, role));
        user.setLocation(location);
        if (id != null) {
            idCheck.start(user, id);
        }
        return new AuthResponse(jwt.issue(user), UserResponse.of(user));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    /** Second step of sign-up: the emailed code creates the account. Optionally remembers this device. */
    @Transactional(noRollbackFor = ApiException.class)
    public AuthResponse registerVerify(VerifyLoginRequest req) {
        User user = signup.verify(req.challengeId(), req.code());
        AuthResponse ok = new AuthResponse(jwt.issue(user), UserResponse.of(user));
        return req.trustDevice() ? ok.withDeviceToken(twoFactor.trustDevice(user)) : ok;
    }

    public void registerResend(ResendCodeRequest req) {
        signup.resend(req.challengeId());
    }

    @Transactional
    public AuthResponse login(LoginRequest req) {
        String identifier = normalizeLoginKey(req.resolvedIdentifier());
        User user = users.findByEmailIgnoreCase(identifier)
                .or(() -> users.findByUsernameIgnoreCase(identifier))
                .or(() -> users.findByPhone(normalizePhone(identifier)))
                .orElse(null);
        if (user == null) {
            encoder.matches(req.password(), dummyHash); // unknown accounts take as long as known ones
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid email, username or phone, or password");
        }
        String pwKey = "pw:" + user.getId();
        // The slot is taken before the (slow) password check, so parallel guesses can't all slip under the limit.
        // A correct password clears the count again.
        if (!rateLimiter.tryAcquire(pwKey, WRONG_PASSWORD_LIMIT, WRONG_PASSWORD_WINDOW)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many wrong passwords. Please try again in 15 minutes.");
        }
        if (!encoder.matches(req.password(), user.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid email, username or phone, or password");
        }
        rateLimiter.reset(pwKey);
        refuseBanned(user);
        if (twoFactor.codeNeeded(user, req.deviceToken())) {
            return AuthResponse.codeSent(twoFactor.start(user), TwoFactorService.maskEmail(user.getEmail()));
        }
        return new AuthResponse(jwt.issue(user), UserResponse.of(user));
    }

    /** Second step of login: the emailed code. Optionally remembers this device so it skips the code for a while. */
    @Transactional(noRollbackFor = ApiException.class)
    public AuthResponse verifyLogin(VerifyLoginRequest req) {
        User user = twoFactor.verify(req.challengeId(), req.code());
        refuseBanned(user); // banned while the code was on its way
        AuthResponse ok = new AuthResponse(jwt.issue(user), UserResponse.of(user));
        return req.trustDevice() ? ok.withDeviceToken(twoFactor.trustDevice(user)) : ok;
    }

    public void resendCode(ResendCodeRequest req) {
        twoFactor.resend(req.challengeId());
    }

    private static void refuseBanned(User user) {
        if (user.isBanned()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "This account has been banned. Contact We Care support if you think this is a mistake.");
        }
    }

    private String normalizeLoginKey(String value) {
        if (value == null) {
            return "";
        }
        return value.trim();
    }

    /** International form, so "010 0000 0003", "00201000000003" and "+201000000003" are the same phone. */
    String normalizePhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String p = phone.replaceAll("[\\s().\\-]", "");
        if (p.startsWith("00")) {
            p = "+" + p.substring(2);
        } else if (p.startsWith("0")) {
            p = phonePrefix + p.substring(1);
        }
        return p.isBlank() ? null : p;
    }

    /** Default username from the email, made unique with a number if taken. */
    private String freeUsername(String email) {
        String base = email.substring(0, email.indexOf('@')).replaceAll("[^A-Za-z0-9._]", "");
        if (base.length() < 3) base = "user" + base;
        String candidate = base;
        for (int i = 2; users.existsByUsernameIgnoreCase(candidate); i++) {
            candidate = base + i;
        }
        return candidate;
    }

    /** Changes the password and logs out every other device; the caller gets a fresh token to stay logged in. */
    @Transactional
    public AuthResponse changePassword(Long userId, ChangePasswordRequest req) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("User"));
        if (!encoder.matches(req.currentPassword(), user.getPasswordHash())) {
            throw ApiException.badRequest("Current password is wrong");
        }
        user.setPasswordHash(encoder.encode(req.newPassword()));
        twoFactor.forgetUser(userId); // every device must enter a code again
        user.bumpTokenVersion(); // every older token stops working
        return new AuthResponse(jwt.issue(user), UserResponse.of(user));
    }

    /** A new token for a logged-in user, so an active session keeps going past the token's lifetime. */
    @Transactional(readOnly = true)
    public AuthResponse refresh(Long userId) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("User"));
        if (user.isDeleted() || user.isBanned()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Please log in again");
        }
        return new AuthResponse(jwt.issue(user), UserResponse.of(user));
    }

    /**
     * Creates the platform admin if no account uses this email yet. An existing account is left alone,
     * so a password changed in the app isn't reset on every restart.
     */
    @Transactional
    public boolean ensureAdmin(String email, String password) {
        String normalized = email.trim().toLowerCase();
        var existing = users.findByEmailIgnoreCase(normalized);
        if (existing.isPresent()) {
            if (existing.get().getRole() != Role.ADMIN) {
                throw new IllegalStateException(normalized + " already belongs to a non-admin account");
            }
            return false;
        }
        users.save(new User(normalized, encoder.encode(password), "Platform Admin", null, freeUsername(normalized), Role.ADMIN));
        return true;
    }

    @Transactional(readOnly = true)
    public UserResponse me(Long userId) {
        return users.findById(userId).map(UserResponse::of).orElseThrow(() -> ApiException.notFound("User"));
    }
}
