package com.wecare.barber.service.payment;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

/**
 * Paymob settings (app.payments.paymob.* in application.yml, filled from PAYMOB_* environment variables).
 * Always loaded, because the webhook endpoint exists even while payments are off: without an HMAC secret it simply
 * rejects every call. toString() never includes the keys.
 */
@Component
public class PaymobSettings {

    private final String baseUrl;
    private final String secretKey;
    private final String publicKey;
    private final String hmacSecret;
    private final List<Integer> integrationIds;
    private final String publicUrl;

    public PaymobSettings(@Value("${app.payments.paymob.base-url:https://accept.paymob.com}") String baseUrl,
                          @Value("${app.payments.paymob.secret-key:}") String secretKey,
                          @Value("${app.payments.paymob.public-key:}") String publicKey,
                          @Value("${app.payments.paymob.hmac-secret:}") String hmacSecret,
                          @Value("${app.payments.paymob.integration-ids:}") String integrationIds,
                          @Value("${app.public-url:}") String publicUrl) {
        this.baseUrl = stripSlash(baseUrl.isBlank() ? "https://accept.paymob.com" : baseUrl.trim());
        this.secretKey = secretKey.trim();
        this.publicKey = publicKey.trim();
        this.hmacSecret = hmacSecret.trim();
        this.integrationIds = Arrays.stream(integrationIds.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).map(Integer::valueOf).toList();
        this.publicUrl = stripSlash(publicUrl.trim());
    }

    private static String stripSlash(String s) {
        return s.endsWith("/") ? s.substring(0, s.length() - 1) : s;
    }

    /** Names of the settings that are missing (names only, never values). */
    public List<String> missing() {
        var m = new java.util.ArrayList<String>();
        if (secretKey.isEmpty()) m.add("PAYMOB_SECRET_KEY");
        if (publicKey.isEmpty()) m.add("PAYMOB_PUBLIC_KEY");
        if (hmacSecret.isEmpty()) m.add("PAYMOB_HMAC_SECRET");
        if (integrationIds.isEmpty()) m.add("PAYMOB_INTEGRATION_IDS");
        if (publicUrl.isEmpty()) m.add("APP_PUBLIC_URL");
        return m;
    }

    public String baseUrl() { return baseUrl; }
    public String secretKey() { return secretKey; }
    public String publicKey() { return publicKey; }
    public String hmacSecret() { return hmacSecret; }
    public List<Integer> integrationIds() { return integrationIds; }
    public String publicUrl() { return publicUrl; }

    @Override
    public String toString() {
        return "PaymobSettings[baseUrl=" + baseUrl + ", integrationIds=" + integrationIds + ", keys=<hidden>]";
    }
}
