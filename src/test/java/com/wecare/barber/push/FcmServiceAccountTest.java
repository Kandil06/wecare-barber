package com.wecare.barber.push;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The service-account JSON and the RS256 JWT for Google's OAuth server, with a throwaway RSA key. */
class FcmServiceAccountTest {

    static final ObjectMapper mapper = new ObjectMapper();
    static KeyPair keys;
    static String json;

    @BeforeAll
    static void makeKey() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        keys = gen.generateKeyPair();
        json = serviceAccountJson(keys, "https://oauth2.googleapis.com/token");
    }

    /** Same shape as the file Firebase hands out (PEM with real newlines inside the JSON string). */
    static String serviceAccountJson(KeyPair keys, String tokenUri) throws Exception {
        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(keys.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        return mapper.writeValueAsString(Map.of(
                "type", "service_account",
                "project_id", "wecare-test",
                "private_key_id", "abc123",
                "private_key", pem,
                "client_email", "firebase-adminsdk@wecare-test.iam.gserviceaccount.com",
                "token_uri", tokenUri));
    }

    @Test
    void jwtHasGoogleClaimsAndValidRs256Signature() throws Exception {
        FcmServiceAccount account = FcmServiceAccount.parse(json, mapper);
        Instant now = Instant.parse("2026-11-05T10:00:00Z");

        String jwt = account.signedJwt(now, mapper);
        String[] parts = jwt.split("\\.");
        assertThat(parts).hasSize(3);
        assertThat(jwt).doesNotContain("=").doesNotContain("+").doesNotContain("/"); // base64url, no padding

        JsonNode header = mapper.readTree(Base64.getUrlDecoder().decode(parts[0]));
        assertThat(header.get("alg").asText()).isEqualTo("RS256");
        assertThat(header.get("typ").asText()).isEqualTo("JWT");

        JsonNode claims = mapper.readTree(Base64.getUrlDecoder().decode(parts[1]));
        assertThat(claims.get("iss").asText()).isEqualTo("firebase-adminsdk@wecare-test.iam.gserviceaccount.com");
        assertThat(claims.get("scope").asText()).isEqualTo("https://www.googleapis.com/auth/firebase.messaging");
        assertThat(claims.get("aud").asText()).isEqualTo("https://oauth2.googleapis.com/token");
        assertThat(claims.get("iat").asLong()).isEqualTo(now.getEpochSecond());
        assertThat(claims.get("exp").asLong()).isEqualTo(now.getEpochSecond() + 3600);

        Signature verify = Signature.getInstance("SHA256withRSA");
        verify.initVerify(keys.getPublic());
        verify.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        assertThat(verify.verify(Base64.getUrlDecoder().decode(parts[2]))).isTrue();
    }

    @Test
    void acceptsBase64EncodedJson_andDefaultsTheTokenUri() throws Exception {
        String noUri = mapper.writeValueAsString(((Map<?, ?>) mapper.readValue(json, Map.class)).entrySet().stream()
                .filter(e -> !e.getKey().equals("token_uri"))
                .collect(java.util.stream.Collectors.toMap(e -> e.getKey(), e -> e.getValue())));
        String b64 = Base64.getEncoder().encodeToString(noUri.getBytes(StandardCharsets.UTF_8));

        FcmServiceAccount account = FcmServiceAccount.parse(b64, mapper);
        assertThat(account.projectId()).isEqualTo("wecare-test");
        assertThat(account.tokenUri()).isEqualTo("https://oauth2.googleapis.com/token");
    }

    @Test
    void neverShowsTheKey() {
        FcmServiceAccount account = FcmServiceAccount.parse(json, mapper);
        String keyBody = Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded()).substring(0, 40);
        assertThat(account.toString()).doesNotContain(keyBody).doesNotContain("PRIVATE KEY");

        // Broken input: the error message must not echo what was given (Jackson's own messages would).
        String broken = json.substring(0, json.length() - 5);
        assertThatThrownBy(() -> FcmServiceAccount.parse(broken, mapper))
                .isInstanceOf(IllegalArgumentException.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("PRIVATE").doesNotContain(keyBody));
        assertThatThrownBy(() -> FcmServiceAccount.parse("{\"project_id\":\"x\",\"client_email\":\"a@b\",\"private_key\":\"nope\"}", mapper))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("private_key");
        assertThatThrownBy(() -> FcmServiceAccount.parse("{\"project_id\":\"x\"}", mapper))
                .hasMessageContaining("client_email");
    }
}
