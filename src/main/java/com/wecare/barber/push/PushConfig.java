package com.wecare.barber.push;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;

/**
 * Phone push is off until a Firebase service account is given, through FIREBASE_SERVICE_ACCOUNT_JSON (the whole
 * JSON, or the JSON base64-encoded) or FIREBASE_SERVICE_ACCOUNT_FILE (a path to the JSON file). A broken value
 * doesn't stop the server: push stays off and the reason is logged (never the key itself).
 */
@Configuration
public class PushConfig {

    private static final Logger log = LoggerFactory.getLogger(PushConfig.class);

    @Bean
    PushSender pushSender(@Value("${app.push.firebase.service-account-json:}") String json,
                          @Value("${app.push.firebase.service-account-file:}") String file,
                          ObjectMapper mapper, Clock clock) {
        String source = json;
        if ((source == null || source.isBlank()) && file != null && !file.isBlank()) {
            try {
                source = Files.readString(Path.of(file.trim()));
            } catch (IOException e) {
                log.warn("Push notifications: push off, FIREBASE_SERVICE_ACCOUNT_FILE can't be read ({})", e.getClass().getSimpleName());
                return new NoopPushSender();
            }
        }
        if (source == null || source.isBlank()) {
            log.info("Push notifications: push off (set FIREBASE_SERVICE_ACCOUNT_JSON or FIREBASE_SERVICE_ACCOUNT_FILE to turn it on)");
            return new NoopPushSender();
        }
        try {
            FcmServiceAccount account = FcmServiceAccount.parse(source, mapper);
            log.info("Push notifications: on (Firebase project {})", account.projectId());
            return new FcmPushSender(account, mapper, clock);
        } catch (IllegalArgumentException e) {
            // Our own messages only: they never contain the key.
            log.warn("Push notifications: push off, {}", e.getMessage());
            return new NoopPushSender();
        }
    }
}
