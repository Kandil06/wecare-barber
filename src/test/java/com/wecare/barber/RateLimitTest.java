package com.wecare.barber;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Per-network limits on the auth endpoints and the per-account wrong-password limit. */
@SpringBootTest(properties = {
        "app.rate-limit.enabled=true",
        "app.rate-limit.attempts-per-ip=12",
        "app.rate-limit.emails-per-ip=3"
})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class RateLimitTest {

    @Autowired
    MockMvc mvc;

    @Test
    void loginFromOneNetwork_isRefusedAfterTheLimit() throws Exception {
        String ip = "203.0.113.1";
        for (int i = 0; i < 12; i++) {
            login(ip, "nobody-" + i + "@test.com", "password123").andExpect(status().isUnauthorized());
        }
        login(ip, "nobody@test.com", "password123")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "600"))
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.detail").value("Too many attempts from this network. Please try again later."));
    }

    @Test
    void anEncodedPath_countsAsTheSameEndpoint_andThe429CarriesCorsHeaders() throws Exception {
        String ip = "203.0.113.9";
        for (int i = 0; i < 12; i++) {
            login(ip, "enc-" + i + "@test.com", "password123").andExpect(status().isUnauthorized());
        }
        // "%6C" is "l": the limit must not be dodged by spelling the path differently.
        mvc.perform(post(java.net.URI.create("/api/auth/%6Cogin")).header("X-Forwarded-For", ip)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"enc@test.com\",\"password\":\"password123\"}"))
                .andExpect(status().isTooManyRequests());
        // The phone app calls from capacitor://localhost and can only read the answer with CORS headers.
        mvc.perform(post("/api/auth/login").header("X-Forwarded-For", ip).header("Origin", "capacitor://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"identifier\":\"enc@test.com\",\"password\":\"password123\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Access-Control-Allow-Origin", "capacitor://localhost"));
    }

    @Test
    void differentForwardedForAddresses_areCountedSeparately() throws Exception {
        for (int i = 0; i < 3; i++) {
            register("203.0.113.2", "rl-sep-" + i + "@test.com").andExpect(status().isCreated());
        }
        register("203.0.113.2", "rl-sep-x@test.com").andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "3600"));
        // Another client behind the same proxy; only the first X-Forwarded-For value counts.
        register("203.0.113.3, 203.0.113.2", "rl-sep-y@test.com").andExpect(status().isCreated());
    }

    @Test
    void tenWrongPasswords_lockTheAccount_evenForTheRightPassword() throws Exception {
        String email = "rl-lock@test.com";
        register("198.51.100.1", email).andExpect(status().isCreated());
        for (int i = 0; i < 10; i++) {
            // A new network each time, so only the per-account limit applies.
            login("198.51.100." + (10 + i), email, "wrong-password").andExpect(status().isUnauthorized());
        }
        login("198.51.100.50", email, "password123")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value("Too many wrong passwords. Please try again in 15 minutes."));
    }

    @Test
    void rightPasswordBeforeTheLimit_resetsTheCount() throws Exception {
        String email = "rl-reset@test.com";
        register("198.51.100.2", email).andExpect(status().isCreated());
        for (int i = 0; i < 9; i++) {
            login("198.51.100.60", email, "wrong-password").andExpect(status().isUnauthorized());
        }
        login("198.51.100.61", email, "password123").andExpect(status().isOk());
        for (int i = 0; i < 9; i++) {
            login("198.51.100.62", email, "wrong-password").andExpect(status().isUnauthorized());
        }
        login("198.51.100.63", email, "password123").andExpect(status().isOk());
    }

    private ResultActions login(String ip, String identifier, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").header("X-Forwarded-For", ip)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"identifier":"%s","password":"%s"}""".formatted(identifier, password)));
    }

    private ResultActions register(String ip, String email) throws Exception {
        return mvc.perform(post("/api/auth/register").header("X-Forwarded-For", ip)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email":"%s","password":"password123","fullName":"Test","role":"CUSTOMER"}""".formatted(email)));
    }
}
