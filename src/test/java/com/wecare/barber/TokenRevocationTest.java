package com.wecare.barber;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Changing the password logs out other devices; tokens can be refreshed; tokens from before "tv" still work. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class TokenRevocationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Value("${app.jwt.secret}")
    String secret;

    @Test
    void changingPassword_revokesOldTokens_butKeepsThisDeviceLoggedIn() throws Exception {
        String oldToken = register("tr-a@test.com");
        call(get("/api/auth/me"), oldToken, null, 200);

        JsonNode changed = call(post("/api/auth/password"), oldToken, """
                {"currentPassword":"password123","newPassword":"new-password-456"}""", 200);
        String newToken = changed.get("token").asText();
        assertThat(changed.get("user").get("email").asText()).isEqualTo("tr-a@test.com");

        call(get("/api/auth/me"), oldToken, null, 401);
        assertThat(call(get("/api/auth/me"), newToken, null, 200).get("email").asText()).isEqualTo("tr-a@test.com");
    }

    @Test
    void refresh_returnsAWorkingToken() throws Exception {
        String token = register("tr-b@test.com");

        JsonNode refreshed = call(post("/api/auth/refresh"), token, null, 200);
        String fresh = refreshed.get("token").asText();
        assertThat(fresh).isNotBlank();
        assertThat(refreshed.get("user").get("email").asText()).isEqualTo("tr-b@test.com");
        call(get("/api/auth/me"), fresh, null, 200);

        call(post("/api/auth/refresh"), null, null, 401);
    }

    @Test
    void tokenWithoutVersionClaim_isAcceptedForVersionZero() throws Exception {
        String token = register("tr-c@test.com");
        long id = call(get("/api/auth/me"), token, null, 200).get("id").asLong();

        // Signed like tokens were before the "tv" claim existed.
        Instant now = Instant.now();
        String legacy = Jwts.builder()
                .subject(Long.toString(id))
                .claim("email", "tr-c@test.com")
                .claim("role", "CUSTOMER")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(Duration.ofDays(1))))
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                .compact();
        call(get("/api/auth/me"), legacy, null, 200);

        // ...and stops working once the account's version goes up.
        call(post("/api/auth/password"), token, """
                {"currentPassword":"password123","newPassword":"new-password-456"}""", 200);
        call(get("/api/auth/me"), legacy, null, 401);
    }

    private String register(String email) throws Exception {
        return call(post("/api/auth/register"), null, """
                {"email":"%s","password":"password123","fullName":"Test","role":"CUSTOMER"}""".formatted(email), 201)
                .get("token").asText();
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, String body, int expected) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        String res = mvc.perform(req).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return res.isEmpty() ? null : json.readTree(res);
    }
}
