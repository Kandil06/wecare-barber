package com.wecare.barber.service;

import com.wecare.barber.domain.User;
import com.wecare.barber.security.RateLimiter;
import com.wecare.barber.web.ApiException;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Emails the two-factor login code, in Arabic and English.
 *
 * <p>The mail server comes from MAIL_HOST / MAIL_PORT / MAIL_USERNAME / MAIL_PASSWORD (for example Brevo's SMTP relay).
 * When MAIL_HOST is empty: in dev the code is written to the server log so you can test without a mail account;
 * in production login answers "try again later", because a code nobody receives would lock everyone out silently.
 */
@Component
public class LoginCodeMailer {

    private static final Logger log = LoggerFactory.getLogger(LoginCodeMailer.class);

    private final ObjectProvider<JavaMailSender> sender;
    private final String host;
    private final String from;
    private final boolean logCodes;
    private final boolean enabled;

    private final Environment env;

    /** Sign-up emails, and separately password-reset emails, per address per 24 hours. Counted apart, so
     *  someone flooding an address with sign-up codes can't stop its owner from resetting their password. */
    static final int MAX_EMAILS_PER_ADDRESS = 8;
    private final RateLimiter rateLimiter;

    public LoginCodeMailer(ObjectProvider<JavaMailSender> sender, Environment env,
                           @Value("${spring.mail.host:}") String host,
                           @Value("${app.two-factor.mail-from}") String from,
                           @Value("${app.two-factor.log-codes:false}") boolean logCodes,
                           @Value("${app.two-factor.enabled:true}") boolean enabled,
                           RateLimiter rateLimiter) {
        this.rateLimiter = rateLimiter;
        this.sender = sender;
        this.env = env;
        this.host = host;
        this.from = from;
        this.logCodes = logCodes;
        this.enabled = enabled;
    }

    @PostConstruct
    void warnIfNotSetUp() {
        if (logCodes && env.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("app.two-factor.log-codes must never be on in production: it writes login codes to the log.");
        }
        if (enabled && host.isBlank()) {
            if (logCodes) {
                log.warn("MAIL_HOST is not set: two-factor login codes will be written to this log instead of emailed.");
            } else {
                log.error("MAIL_HOST is not set: nobody can receive a login code, so nobody can log in. "
                        + "Set MAIL_HOST, MAIL_USERNAME and MAIL_PASSWORD (see deploy/PUBLISH-GUIDE.md).");
            }
        }
    }

    public void send(User user, String code, long validMinutes) {
        deliver(user.getEmail(), "user " + user.getId(), "login",
                "رمز الدخول إلى We Care: " + code + " | Your We Care login code",
                """
                رمز الدخول الخاص بك هو: %1$s
                صالح لمدة %2$d دقائق. لا تشارك هذا الرمز مع أي شخص، فريق We Care لن يطلبه منك أبداً.
                إذا لم تحاول تسجيل الدخول، غيّر كلمة المرور الآن.

                Your We Care login code is: %1$s
                It is valid for %2$d minutes. Don't share it with anyone; We Care staff will never ask for it.
                If you didn't try to log in, change your password now.
                """.formatted(code, validMinutes), code);
    }

    /** The code that confirms an email address while signing up (no account exists yet, so only the address is known). */
    public void sendSignupCode(String email, String code, long validMinutes) {
        checkRecipientCap("signup", email);
        deliver(email, "sign-up", "sign-up",
                "رمز تأكيد بريدك في We Care: " + code + " | Confirm your email for We Care",
                """
                مرحباً بك في We Care! رمز تأكيد بريدك الإلكتروني هو: %1$s
                صالح لمدة %2$d دقائق. لا تشارك هذا الرمز مع أي شخص، فريق We Care لن يطلبه منك أبداً.
                إذا لم تقم بإنشاء حساب، تجاهل هذه الرسالة.

                Welcome to We Care! Your email confirmation code is: %1$s
                It is valid for %2$d minutes. Don't share it with anyone; We Care staff will never ask for it.
                If you didn't create an account, ignore this email.
                """.formatted(code, validMinutes), code);
    }

    /**
     * Counts one email to this address and refuses it once the address had MAX_EMAILS_PER_ADDRESS in a day,
     * so nobody can flood someone else's inbox with sign-up or password-reset codes.
     * Not used for the normal login code, which is only sent after the right password.
     */
    public void checkRecipientCap(String kind, String email) {
        String key = "mail-" + kind + ":" + email.trim().toLowerCase();
        if (!rateLimiter.tryAcquire(key, MAX_EMAILS_PER_ADDRESS, Duration.ofDays(1))) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many emails were sent to this address today. Please try again tomorrow.");
        }
    }

    /** The code that lets someone who forgot their password choose a new one. */
    public void sendPasswordResetCode(String email, String code, long validMinutes) {
        checkRecipientCap("reset", email);
        deliver(email, "password reset", "password reset",
                "رمز إعادة تعيين كلمة المرور في We Care: " + code + " | Your We Care password reset code",
                """
                رمز إعادة تعيين كلمة المرور الخاص بك هو: %1$s
                صالح لمدة %2$d دقائق. لا تشارك هذا الرمز مع أي شخص، فريق We Care لن يطلبه منك أبداً.
                إذا لم تطلب إعادة تعيين كلمة المرور، تجاهل هذه الرسالة؛ كلمة المرور الخاصة بك لم تتغير.

                Your We Care password reset code is: %1$s
                It is valid for %2$d minutes. Don't share it with anyone; We Care staff will never ask for it.
                If you didn't ask to reset your password, ignore this email; your password hasn't changed.
                """.formatted(code, validMinutes), code);
    }

    private void deliver(String to, String who, String kind, String subject, String text, String code) {
        if (host.isBlank()) {
            if (logCodes) {
                log.warn("{} code for {}: {}", kind, to, code);
                return;
            }
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Codes can't be emailed right now. Please try again later.");
        }
        SimpleMailMessage msg = new SimpleMailMessage();
        msg.setFrom(from);
        msg.setTo(to);
        msg.setSubject(subject);
        msg.setText(text);
        try {
            sender.getObject().send(msg);
        } catch (MailException e) {
            log.error("Could not email the {} code to {}: {}", kind, who, e.getMessage());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Codes can't be emailed right now. Please try again later.");
        }
    }
}
