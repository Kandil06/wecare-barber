package com.wecare.barber.service;

import com.wecare.barber.domain.Role;
import com.wecare.barber.domain.User;
import com.wecare.barber.dto.Dtos.AuthResponse;
import com.wecare.barber.dto.Dtos.ChangePasswordRequest;
import com.wecare.barber.dto.Dtos.LoginRequest;
import com.wecare.barber.dto.Dtos.RegisterRequest;
import com.wecare.barber.dto.Dtos.UserResponse;
import com.wecare.barber.repo.UserRepository;
import com.wecare.barber.security.JwtService;
import com.wecare.barber.web.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final JwtService jwt;

    private final String phonePrefix;

    public AuthService(UserRepository users, PasswordEncoder encoder, JwtService jwt,
                       @Value("${app.region.phone-prefix:+20}") String phonePrefix) {
        this.users = users;
        this.encoder = encoder;
        this.jwt = jwt;
        this.phonePrefix = phonePrefix;
    }

    @Transactional
    public AuthResponse register(RegisterRequest req) {
        Role role = req.role() == null ? Role.CUSTOMER : req.role();
        if (role == Role.ADMIN) {
            throw ApiException.badRequest("Cannot self-register as ADMIN");
        }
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
        User user = users.save(new User(email, encoder.encode(req.password()), req.fullName().trim(), normalizedPhone,
                normalizedUsername, role));
        return new AuthResponse(jwt.issue(user), UserResponse.of(user));
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest req) {
        String identifier = normalizeLoginKey(req.resolvedIdentifier());
        User user = users.findByEmailIgnoreCase(identifier)
                .or(() -> users.findByUsernameIgnoreCase(identifier))
                .or(() -> users.findByPhone(normalizePhone(identifier)))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Invalid email, username or phone, or password"));
        if (!encoder.matches(req.password(), user.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid email, username or phone, or password");
        }
        return new AuthResponse(jwt.issue(user), UserResponse.of(user));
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

    @Transactional
    public void changePassword(Long userId, ChangePasswordRequest req) {
        User user = users.findById(userId).orElseThrow(() -> ApiException.notFound("User"));
        if (!encoder.matches(req.currentPassword(), user.getPasswordHash())) {
            throw ApiException.badRequest("Current password is wrong");
        }
        user.setPasswordHash(encoder.encode(req.newPassword()));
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
