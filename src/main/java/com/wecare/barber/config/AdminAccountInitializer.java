package com.wecare.barber.config;

import com.wecare.barber.service.AuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Creates the platform admin from ADMIN_EMAIL / ADMIN_PASSWORD at startup (all profiles).
 * Keep the password in the environment, never in application.yml or git.
 */
@Component
@Order(1)
public class AdminAccountInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminAccountInitializer.class);
    static final int MIN_PASSWORD_LENGTH = 12;

    private final AuthService auth;
    private final String email;
    private final String password;

    public AdminAccountInitializer(AuthService auth,
                                   @Value("${app.admin.email:}") String email,
                                   @Value("${app.admin.password:}") String password) {
        this.auth = auth;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(String... args) {
        if (email.isBlank() || password.isBlank()) {
            log.info("ADMIN_EMAIL / ADMIN_PASSWORD not set: no admin account created");
            return;
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException("ADMIN_PASSWORD must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }
        if (auth.ensureAdmin(email, password)) {
            log.info("Created admin account {}", email);
        }
    }
}
