package com.wecare.barber.service;

import com.wecare.barber.domain.LoginChallenge;
import com.wecare.barber.domain.TrustedDevice;
import com.wecare.barber.domain.User;
import com.wecare.barber.repo.LoginChallengeRepository;
import com.wecare.barber.repo.TrustedDeviceRepository;
import com.wecare.barber.web.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Two-factor login by email: after the password is accepted, a 6-digit code is emailed and must be typed in.
 * A device the user chose to trust skips the code until the trust runs out. Settings live in app.two-factor.
 */
@Service
public class TwoFactorService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final LoginChallengeRepository challenges;
    private final TrustedDeviceRepository devices;
    private final LoginCodeMailer mailer;
    private final Clock clock;

    private final boolean enabled;
    private final Duration codeTtl;
    private final int maxAttempts;
    private final Duration lockout;
    private final Duration resendAfter;
    private final int maxSends;
    private final Duration trustFor;
    private final Set<String> exemptEmails;

    public TwoFactorService(LoginChallengeRepository challenges, TrustedDeviceRepository devices, LoginCodeMailer mailer,
                            Clock clock,
                            @Value("${app.two-factor.enabled:true}") boolean enabled,
                            @Value("${app.two-factor.code-ttl:PT10M}") Duration codeTtl,
                            @Value("${app.two-factor.max-attempts:5}") int maxAttempts,
                            @Value("${app.two-factor.lockout:PT30M}") Duration lockout,
                            @Value("${app.two-factor.resend-after:PT60S}") Duration resendAfter,
                            @Value("${app.two-factor.max-sends:5}") int maxSends,
                            @Value("${app.two-factor.trust-device-for:P30D}") Duration trustFor,
                            @Value("${app.two-factor.exempt-emails:}") List<String> exemptEmails) {
        this.challenges = challenges;
        this.devices = devices;
        this.mailer = mailer;
        this.clock = clock;
        this.enabled = enabled;
        this.codeTtl = codeTtl;
        this.maxAttempts = maxAttempts;
        this.lockout = lockout;
        this.resendAfter = resendAfter;
        this.maxSends = maxSends;
        this.trustFor = trustFor;
        this.exemptEmails = exemptEmails.stream().map(e -> e.trim().toLowerCase(Locale.ROOT))
                .filter(e -> !e.isEmpty()).collect(Collectors.toUnmodifiableSet());
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** Store-review demo accounts that never get a code (app.two-factor.exempt-emails). */
    public boolean isExempt(String email) {
        return email != null && exemptEmails.contains(email.trim().toLowerCase(Locale.ROOT));
    }

    /** False when 2FA is off, the account is exempt (store-review demo accounts), or this device is trusted. */
    @Transactional(readOnly = true)
    public boolean codeNeeded(User user, String deviceToken) {
        if (!enabled || exemptEmails.contains(user.getEmail().toLowerCase(Locale.ROOT))) {
            return false;
        }
        if (deviceToken == null || deviceToken.isBlank()) {
            return true;
        }
        Instant now = Instant.now(clock);
        return devices.findByTokenHash(sha256(deviceToken))
                .filter(d -> d.getUser().getId().equals(user.getId()) && d.getExpiresAt().isAfter(now))
                .isEmpty();
    }

    /**
     * Emails a code and returns the challenge id the app must send back with it.
     * An account has one pending challenge: logging in again while a code is still valid reuses it (no extra
     * email within the resend delay, wrong-guess count kept), and after too many wrong codes the account is
     * locked for a while. Together this stops anyone who knows a password from getting unlimited guesses.
     */
    @Transactional
    public String start(User user) {
        Instant now = Instant.now(clock);
        challenges.deleteExpired(now);
        LoginChallenge existing = challenges.findByUserForUpdate(user.getId()).orElse(null);
        if (existing != null) {
            if (existing.isLocked(now)) {
                throw lockedError(existing, now);
            }
            if (existing.getSends() >= maxSends) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many codes sent. Please try again later.");
            }
            if (now.isBefore(existing.getLastSentAt().plus(resendAfter))) {
                return existing.getId(); // the code was just emailed: don't send another
            }
            sendNewCode(existing, now);
            return existing.getId();
        }
        LoginChallenge challenge = new LoginChallenge(UUID.randomUUID().toString(), user);
        sendNewCode(challenge, now);
        return challenge.getId();
    }

    /**
     * Checks the code. Wrong guesses are counted even though an error is thrown (noRollbackFor),
     * otherwise the attempt limit would never be reached.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public User verify(String challengeId, String code) {
        LoginChallenge challenge = live(challengeId);
        String typed = code == null ? "" : code.replaceAll("\\s", "");
        if (!MessageDigest.isEqual(hashCode(challenge.getId(), typed).getBytes(StandardCharsets.US_ASCII),
                challenge.getCodeHash().getBytes(StandardCharsets.US_ASCII))) {
            challenge.addAttempt();
            int left = maxAttempts - challenge.getAttempts();
            if (left <= 0) {
                challenge.lock(Instant.now(clock).plus(lockout));
                throw lockedError(challenge, Instant.now(clock));
            }
            throw ApiException.badRequest("Wrong code. " + left + (left == 1 ? " try" : " tries") + " left.");
        }
        challenges.delete(challenge);
        return challenge.getUser();
    }

    @Transactional
    public void resend(String challengeId) {
        LoginChallenge challenge = live(challengeId);
        Instant now = Instant.now(clock);
        long wait = Duration.between(now, challenge.getLastSentAt().plus(resendAfter)).toSeconds();
        if (wait > 0) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Please wait " + wait + " seconds before asking for a new code.");
        }
        if (challenge.getSends() >= maxSends) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many codes sent. Please log in again later.");
        }
        sendNewCode(challenge, now);
    }

    /** Remembers this device; returns the token the app stores and sends with later logins. */
    @Transactional
    public String trustDevice(User user) {
        Instant now = Instant.now(clock);
        devices.deleteExpired(now);
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        devices.save(new TrustedDevice(user, sha256(token), now.plus(trustFor)));
        return token;
    }

    /** After a password change or account deletion, every device must enter a code again. */
    @Transactional
    public void forgetUser(Long userId) {
        devices.deleteByUser(userId);
        challenges.deleteByUser(userId);
    }

    /** "o***@gmail.com", so the screen can say where the code went without showing the whole address. */
    public static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 0) return "***";
        return email.charAt(0) + "***" + email.substring(at);
    }

    private LoginChallenge live(String challengeId) {
        LoginChallenge challenge = challengeId == null ? null : challenges.findByIdForUpdate(challengeId).orElse(null);
        if (challenge == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "This code has expired. Please log in again.");
        }
        Instant now = Instant.now(clock);
        if (challenge.isLocked(now)) {
            throw lockedError(challenge, now);
        }
        if (!challenge.getExpiresAt().isAfter(now)) {
            challenges.delete(challenge);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "This code has expired. Please log in again.");
        }
        return challenge;
    }

    private static ApiException lockedError(LoginChallenge challenge, Instant now) {
        long minutes = Math.max(1, (Duration.between(now, challenge.getLockedUntil()).toSeconds() + 59) / 60);
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                "Too many wrong codes. Try again in " + minutes + (minutes == 1 ? " minute." : " minutes."));
    }

    private void sendNewCode(LoginChallenge challenge, Instant now) {
        String code = "%06d".formatted(RANDOM.nextInt(1_000_000));
        challenge.newCode(hashCode(challenge.getId(), code), now, now.plus(codeTtl));
        challenges.save(challenge);
        mailer.send(challenge.getUser(), code, codeTtl.toMinutes());
    }

    /** Also used by SignupVerificationService, so both kinds of code are hashed the same way. */
    static String hashCode(String challengeId, String code) {
        return sha256(challengeId + ":" + code);
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
