package com.wecare.barber.service;

import com.wecare.barber.domain.OwnerId;
import com.wecare.barber.domain.OwnerLocation;
import com.wecare.barber.domain.PendingRegistration;
import com.wecare.barber.domain.Role;
import com.wecare.barber.domain.User;
import com.wecare.barber.dto.Dtos.AuthResponse;
import com.wecare.barber.repo.PendingRegistrationRepository;
import com.wecare.barber.repo.UserRepository;
import com.wecare.barber.web.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Email check at sign-up: the account is only created after the 6-digit code sent to the address is typed in,
 * so nobody can register an email they don't own. Until then the form data waits in {@link PendingRegistration}.
 *
 * <p>The limits are the same as for the login code (app.two-factor.*): 10 minutes, 5 wrong codes then a 30 minute
 * lock, a new email at most every 60 seconds and at most 5 per sign-up. Switch it off with
 * TWO_FACTOR_VERIFY_SIGNUP=false (or turn all codes off with TWO_FACTOR_ENABLED=false).
 */
@Service
public class SignupVerificationService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final PendingRegistrationRepository pending;
    private final UserRepository users;
    private final LoginCodeMailer mailer;
    private final TwoFactorService twoFactor;
    private final VerificationService idCheck;
    private final Clock clock;

    private final boolean verifySignup;
    private final Duration codeTtl;
    private final int maxAttempts;
    private final Duration lockout;
    private final Duration resendAfter;
    private final int maxSends;

    public SignupVerificationService(PendingRegistrationRepository pending, UserRepository users, LoginCodeMailer mailer,
                                     TwoFactorService twoFactor, VerificationService idCheck, Clock clock,
                                     @Value("${app.two-factor.verify-signup:true}") boolean verifySignup,
                                     @Value("${app.two-factor.code-ttl:PT10M}") Duration codeTtl,
                                     @Value("${app.two-factor.max-attempts:5}") int maxAttempts,
                                     @Value("${app.two-factor.lockout:PT30M}") Duration lockout,
                                     @Value("${app.two-factor.resend-after:PT60S}") Duration resendAfter,
                                     @Value("${app.two-factor.max-sends:5}") int maxSends) {
        this.pending = pending;
        this.users = users;
        this.mailer = mailer;
        this.twoFactor = twoFactor;
        this.idCheck = idCheck;
        this.clock = clock;
        this.verifySignup = verifySignup;
        this.codeTtl = codeTtl;
        this.maxAttempts = maxAttempts;
        this.lockout = lockout;
        this.resendAfter = resendAfter;
        this.maxSends = maxSends;
    }

    /** True when this sign-up must confirm its email first. */
    public boolean required(String email) {
        return verifySignup && twoFactor.isEnabled() && !twoFactor.isExempt(email);
    }

    /**
     * Stores the (already validated) sign-up and emails the code. Signing up again with the same email while a code
     * is pending replaces the stored details, so a typo can be corrected, but doesn't reset the limits: no new email
     * within the resend delay, the wrong-guess count is kept, and a locked address stays locked.
     */
    @Transactional
    public AuthResponse begin(String email, String passwordHash, String fullName, String phone, String username, Role role) {
        return begin(email, passwordHash, fullName, phone, username, role, null, null);
    }

    /** Same, for a shop owner: their location and ID wait with the form and are saved with the account. */
    @Transactional
    public AuthResponse begin(String email, String passwordHash, String fullName, String phone, String username, Role role,
                              OwnerLocation location, OwnerId id) {
        Instant now = Instant.now(clock);
        pending.deleteExpired(now);
        PendingRegistration p = pending.findByEmailForUpdate(email).orElse(null);
        if (p == null) {
            p = new PendingRegistration(UUID.randomUUID().toString(), email);
            p.setDetails(passwordHash, fullName, phone, username, role);
            p.setOwnerDetails(location, id);
            sendNewCode(p, now);
            return codeSent(p);
        }
        if (p.isLocked(now)) {
            throw lockedError(p, now);
        }
        if (p.getSends() >= maxSends) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many codes sent. Please try again later.");
        }
        p.setDetails(passwordHash, fullName, phone, username, role);
        p.setOwnerDetails(location, id);
        if (now.isBefore(p.getLastSentAt().plus(resendAfter))) {
            pending.save(p); // the code was just emailed: keep it, don't send another
            return codeSent(p);
        }
        sendNewCode(p, now);
        return codeSent(p);
    }

    /**
     * Checks the code and creates the account. Wrong guesses are counted even though an error is thrown
     * (noRollbackFor), otherwise the attempt limit would never be reached.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public User verify(String challengeId, String code) {
        PendingRegistration p = live(challengeId);
        String typed = code == null ? "" : code.replaceAll("\\s", "");
        if (!MessageDigest.isEqual(TwoFactorService.hashCode(p.getId(), typed).getBytes(StandardCharsets.US_ASCII),
                p.getCodeHash().getBytes(StandardCharsets.US_ASCII))) {
            p.addAttempt();
            int left = maxAttempts - p.getAttempts();
            if (left <= 0) {
                p.lock(Instant.now(clock).plus(lockout));
                throw lockedError(p, Instant.now(clock));
            }
            throw ApiException.badRequest("Wrong code. " + left + (left == 1 ? " try" : " tries") + " left.");
        }
        // Someone may have taken the email, username or phone while the code was on its way.
        if (users.existsByEmailIgnoreCase(p.getEmail())) {
            throw ApiException.conflict("Email already registered");
        }
        if (users.existsByUsernameIgnoreCase(p.getUsername())) {
            throw ApiException.conflict("Username already registered");
        }
        if (p.getPhone() != null && users.existsByPhone(p.getPhone())) {
            throw ApiException.conflict("Phone already registered");
        }
        User user = users.save(new User(p.getEmail(), p.getPasswordHash(), p.getFullName(), p.getPhone(),
                p.getUsername(), p.getRole()));
        user.setLocation(p.getLocation());
        OwnerId id = p.getOwnerId();
        if (id != null) {
            idCheck.start(user, id); // straight into the moderators' queue
        }
        pending.delete(p);
        return user;
    }

    @Transactional
    public void resend(String challengeId) {
        PendingRegistration p = live(challengeId);
        Instant now = Instant.now(clock);
        long wait = Duration.between(now, p.getLastSentAt().plus(resendAfter)).toSeconds();
        if (wait > 0) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Please wait " + wait + " seconds before asking for a new code.");
        }
        if (p.getSends() >= maxSends) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many codes sent. Please try again later.");
        }
        sendNewCode(p, now);
    }

    private static AuthResponse codeSent(PendingRegistration p) {
        return AuthResponse.codeSent(p.getId(), TwoFactorService.maskEmail(p.getEmail()));
    }

    private PendingRegistration live(String challengeId) {
        PendingRegistration p = challengeId == null ? null : pending.findByIdForUpdate(challengeId).orElse(null);
        if (p == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "This code has expired. Please sign up again.");
        }
        Instant now = Instant.now(clock);
        if (p.isLocked(now)) {
            throw lockedError(p, now);
        }
        if (!p.getExpiresAt().isAfter(now)) {
            pending.delete(p);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "This code has expired. Please sign up again.");
        }
        return p;
    }

    private static ApiException lockedError(PendingRegistration p, Instant now) {
        long minutes = Math.max(1, (Duration.between(now, p.getLockedUntil()).toSeconds() + 59) / 60);
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                "Too many wrong codes. Try again in " + minutes + (minutes == 1 ? " minute." : " minutes."));
    }

    private void sendNewCode(PendingRegistration p, Instant now) {
        String code = "%06d".formatted(RANDOM.nextInt(1_000_000));
        p.newCode(TwoFactorService.hashCode(p.getId(), code), now, now.plus(codeTtl));
        pending.save(p);
        mailer.sendSignupCode(p.getEmail(), code, codeTtl.toMinutes());
    }
}
