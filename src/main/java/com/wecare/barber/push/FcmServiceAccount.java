package com.wecare.barber.push;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The Firebase service account (the JSON file from Firebase console > Project settings > Service accounts), and
 * the signed JWT that Google's OAuth server swaps for an access token. Built with java.security only, so no
 * Google SDK is needed.
 *
 * <p>Error messages never contain the key or the JSON (Jackson's own messages quote the input, so they are
 * replaced). {@link #toString()} leaves the key out too.
 */
public final class FcmServiceAccount {

    static final String SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
    static final String DEFAULT_TOKEN_URI = "https://oauth2.googleapis.com/token";
    static final Duration JWT_LIFETIME = Duration.ofHours(1); // the most Google accepts

    private static final Base64.Encoder B64URL = Base64.getUrlEncoder().withoutPadding();

    private final String projectId;
    private final String clientEmail;
    private final String tokenUri;
    private final PrivateKey privateKey;

    FcmServiceAccount(String projectId, String clientEmail, String tokenUri, PrivateKey privateKey) {
        this.projectId = projectId;
        this.clientEmail = clientEmail;
        this.tokenUri = tokenUri;
        this.privateKey = privateKey;
    }

    /**
     * Reads the service-account JSON. Also accepts the JSON base64-encoded, which is easier to put in a
     * one-line environment variable or a docker-compose .env file.
     */
    public static FcmServiceAccount parse(String jsonOrBase64, ObjectMapper mapper) {
        String text = jsonOrBase64 == null ? "" : jsonOrBase64.trim();
        if (text.isEmpty()) throw new IllegalArgumentException("Firebase service account is empty");
        if (!text.startsWith("{")) {
            try {
                text = new String(Base64.getMimeDecoder().decode(text), StandardCharsets.UTF_8).trim();
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Firebase service account is neither JSON nor base64 JSON");
            }
        }
        JsonNode json;
        try {
            json = mapper.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Firebase service account is not valid JSON");
        }
        if (json == null || !json.isObject()) throw new IllegalArgumentException("Firebase service account is not a JSON object");
        String projectId = required(json, "project_id");
        String clientEmail = required(json, "client_email");
        String pem = required(json, "private_key");
        String tokenUri = json.path("token_uri").asText("");
        if (tokenUri.isBlank()) tokenUri = DEFAULT_TOKEN_URI;
        return new FcmServiceAccount(projectId, clientEmail, tokenUri, parsePrivateKey(pem));
    }

    private static String required(JsonNode json, String field) {
        String v = json.path(field).asText("");
        if (v.isBlank()) throw new IllegalArgumentException("Firebase service account has no " + field);
        return v;
    }

    /** "-----BEGIN PRIVATE KEY-----" PKCS#8 PEM, as Google writes it. */
    static PrivateKey parsePrivateKey(String pem) {
        String body = pem.replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("\\n", "")
                .replaceAll("\\s", "");
        try {
            byte[] der = Base64.getDecoder().decode(body);
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        } catch (IllegalArgumentException | GeneralSecurityException e) {
            throw new IllegalArgumentException("Firebase service account private_key is not a PKCS#8 RSA key");
        }
    }

    /** Claims for Google's OAuth "JWT bearer" grant. */
    Map<String, Object> claims(Instant now) {
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", clientEmail);
        claims.put("scope", SCOPE);
        claims.put("aud", tokenUri);
        claims.put("iat", now.getEpochSecond());
        claims.put("exp", now.plus(JWT_LIFETIME).getEpochSecond());
        return claims;
    }

    /** header.claims.signature, RS256-signed with the service account's private key. */
    String signedJwt(Instant now, ObjectMapper mapper) {
        try {
            String header = B64URL.encodeToString(mapper.writeValueAsBytes(Map.of("alg", "RS256", "typ", "JWT")));
            String payload = B64URL.encodeToString(mapper.writeValueAsBytes(claims(now)));
            String signingInput = header + "." + payload;
            Signature rsa = Signature.getInstance("SHA256withRSA");
            rsa.initSign(privateKey);
            rsa.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + B64URL.encodeToString(rsa.sign());
        } catch (JsonProcessingException | GeneralSecurityException e) {
            throw new IllegalStateException("Could not sign the Firebase JWT", e);
        }
    }

    public String projectId() { return projectId; }
    public String clientEmail() { return clientEmail; }
    public String tokenUri() { return tokenUri; }

    @Override
    public String toString() {
        return "FcmServiceAccount[projectId=" + projectId + ", clientEmail=" + clientEmail + "]";
    }
}
