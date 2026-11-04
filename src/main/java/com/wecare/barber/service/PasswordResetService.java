package com.wecare.barber.service;

import com.wecare.barber.domain.PasswordReset;
import com.wecare.barber.domain.User;
import com.wecare.barber.dto.Dtos.AuthResponse;
import com.wecare.barber.repo.PasswordResetRepository;
import com.wecare.barber.repo.UserRepository;
import com.wecare.barber.security.RateLimiter;
import com.wecare.barber.web.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * "Forgot password": a 6-digit code is emailed to the account's address and, typed in with a new password,
 * replaces the old one. Uses the same limits as the login code (app.two-factor.*: code-ttl, max-attempts,
 * lockout, resend-after, max-sends), but its own table, so a reset code can never be used to log in.
 *
 * <p>Asking for a reset never says whether the address has an account: an unknown, deleted or banned address
 * gets a made-up challenge id that is not stored, and no email is sent.
 */
@Service
public class PasswordResetService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String EXPIRED = "This code has expired. Please start again.";

    private final PasswordResetRepository resets;
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final TwoFactorService twoFactor;
    private final LoginCodeMailer mailer;
    private final RateLimiter rateLimiter;
    private final Clock clock;

    private final Duration codeTtl;
    private final int maxAttempts;
    private final Duration lockout;
    private final Duration resendAfter;
    private final int maxSends;

    public PasswordResetService(PasswordResetRepository resets, UserRepository users, PasswordEncoder encoder,
                                TwoFactorService twoFactor, LoginCodeMailer mailer, Clock clock,
                                @Value("${app.two-factor.code-ttl:PT10M}") Duration codeTtl,
                                @Value("${app.two-factor.max-attempts:5}") int maxAttempts,
                                @Value("${app.two-factor.lockout:PT30M}") Duration lockout,
                                @Value("${app.two-factor.resend-after:PT60S}") Duration resendAfter,
                                @Value("${app.two-factor.max-sends:5}") int maxSends,
                                RateLimiter rateLimiter) {
        this.rateLimiter = rateLimiter;
        this.resets = resets;
        this.users = users;
        this.encoder = encoder;
        this.twoFactor = twoFactor;
        this.mailer = mailer;
        this.clock = clock;
        this.codeTtl = codeTtl;
        this.maxAttempts = maxAttempts;
        this.lockout = lockout;
        this.resendAfter = resendAfter;
        this.maxSends = maxSends;
    }

    /**
     * Emails a reset code if the address belongs to a usable account. The answer looks the same either way.
     * An account has one pending reset: asking again within the resend delay reuses it without another email,
     * and wrong guesses are kept across new codes.
     */
    @Transactional
    public AuthResponse start(String email) {
        String typed = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        String hint = TwoFactorService.maskEmail(typed);
        User user = typed.isEmpty() ? null : users.findByEmailIgnoreCase(typed).orElse(null);
        if (user == null || user.isDeleted() || user.isBanned()) {
            return AuthResponse.codeSent(UUID.randomUUID().toString(), hint); // not stored, nothing sent
        }
        Instant now = Instant.now(clock);
        resets.deleteExpired(now);
        PasswordReset existing = resets.findByUserForUpdate(user.getId()).orElse(null);
        if (existing != null) {
            if (existing.isLocked(now)) {
                throw lockedError(existing, now);
            }
            if (existing.getSends() >= maxSends) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many codes sent. Please try again later.");
            }
            if (now.isBefore(existing.getLastSentAt().plus(resendAfter))) {
                return AuthResponse.codeSent(existing.getId(), hint); // the code was just emailed: don't send another
            }
            sendNewCode(existing, now);
            return AuthResponse.codeSent(existing.getId(), hint);
        }
        PasswordReset reset = new PasswordReset(UUID.randomUUID().toString(), user);
        sendNewCode(reset, now);
        return AuthResponse.codeSent(reset.getId(), hint);
    }

    /** Sends a new code. An unknown id is ignored silently, so made-up ids from start() look the same. */
    @Transactional
    public void resend(String challengeId) {
        PasswordReset reset = challengeId == null ? null : resets.findByIdForUpdate(challengeId).orElse(null);
        if (reset == null) {
            return;
        }
        Instant now = Instant.now(clock);
        if (reset.isLocked(now)) {
            throw lockedError(reset, now);
        }
        if (!reset.getExpiresAt().isAfter(now)) {
            resets.delete(reset);
            return;
        }
        long wait = Duration.between(now, reset.getLastSentAt().plus(resendAfter)).toSeconds();
        if (wait > 0) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Please wait " + wait + " seconds before asking for a new code.");
        }
        if (reset.getSends() >= maxSends) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many codes sent. Please try again later.");
        }
        sendNewCode(reset, now);
    }

    /**
     * Checks the code and sets the new password. Wrong guesses are counted even though an error is thrown
     * (noRollbackFor), otherwise the attempt limit would never be reached. On success every trusted device and
     * pending login code of the account is dropped, and the account is returned so the caller can log it in.
     */
    @Transactional(noRollbackFor = ApiException.class)
    public User reset(String challengeId, String code, String newPassword) {
        PasswordReset reset = live(challengeId);
        String typed = code == null ? "" : code.replaceAll("\\s", "");
        if (!MessageDigest.isEqual(TwoFactorService.hashCode(reset.getId(), typed).getBytes(StandardCharsets.US_ASCII),
                reset.getCodeHash().getBytes(StandardCharsets.US_ASCII))) {
            reset.addAttempt();
            int left = maxAttempts - reset.getAttempts();
            if (left <= 0) {
                reset.lock(Instant.now(clock).plus(lockout));
                throw lockedError(reset, Instant.now(clock));
            }
            throw ApiException.badRequest("Wrong code. " + left + (left == 1 ? " try" : " tries") + " left.");
        }
        User user = reset.getUser();
        if (user.isDeleted()) {
            resets.delete(reset);
            throw new ApiException(HttpStatus.UNAUTHORIZED, EXPIRED);
        }
        if (user.isBanned()) { // banned while the code was on its way
            resets.delete(reset);
            throw new ApiException(HttpStatus.FORBIDDEN, "This account has been banned. Contact We Care support if you think this is a mistake.");
        }
        user.setPasswordHash(encoder.encode(newPassword));
        user.bumpTokenVersion(); // every login token issued before the reset stops working
        twoFactor.forgetUser(user.getId()); // every device must enter a code again
        rateLimiter.reset("pw:" + user.getId()); // wrong passwords typed before the reset no longer block login
        resets.delete(reset);
        return user;
    }

    private PasswordReset live(String challengeId) {
        PasswordReset reset = challengeId == null ? null : resets.findByIdForUpdate(challengeId).orElse(null);
        if (reset == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, EXPIRED);
        }
        Instant now = Instant.now(clock);
        if (reset.isLocked(now)) {
            throw lockedError(reset, now);
        }
        if (!reset.getExpiresAt().isAfter(now)) {
            resets.delete(reset);
            throw new ApiException(HttpStatus.UNAUTHORIZED, EXPIRED);
        }
        return reset;
    }

    private static ApiException lockedError(PasswordReset reset, Instant now) {
        long minutes = Math.max(1, (Duration.between(now, reset.getLockedUntil()).toSeconds() + 59) / 60);
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                "Too many wrong codes. Try again in " + minutes + (minutes == 1 ? " minute." : " minutes."));
    }

    private void sendNewCode(PasswordReset reset, Instant now) {
        String code = "%06d".formatted(RANDOM.nextInt(1_000_000));
        reset.newCode(TwoFactorService.hashCode(reset.getId(), code), now, now.plus(codeTtl));
        resets.save(reset);
        mailer.sendPasswordResetCode(reset.getUser().getEmail(), code, codeTtl.toMinutes());
    }
}
