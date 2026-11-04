package com.wecare.barber;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wecare.barber.service.LoginCodeMailer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Email two-factor login: the code step, its limits, and trusted devices. Turned on here, off for the other tests. */
@SpringBootTest(properties = {"app.two-factor.enabled=true", "app.two-factor.log-codes=true"})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class TwoFactorLoginTest {

    /** A clock the tests can move forward, so expiry and resend limits don't need real waiting. */
    static class MovableClock extends Clock {
        private volatile Duration shift = Duration.ZERO;

        void advance(Duration d) { shift = shift.plus(d); }
        void reset() { shift = Duration.ZERO; }

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return Instant.now().plus(shift); }
    }

    @TestConfiguration
    static class ClockConfig {
        @Bean
        @Primary
        MovableClock movableClock() {
            return new MovableClock();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired MovableClock clock;
    @MockitoBean LoginCodeMailer mailer;

    @BeforeEach
    void freshClockAndMailbox() {
        clock.reset();
        Mockito.clearInvocations(mailer);
    }

    @Test
    void loginAsksForACode_andGivesNoTokenYet() throws Exception {
        register("tf-a@test.com");
        JsonNode res = login("tf-a@test.com", "password123", null);

        assertThat(res.get("twoFactorRequired").asBoolean()).isTrue();
        assertThat(res.get("token").isNull()).isTrue();
        assertThat(res.get("user").isNull()).isTrue();
        assertThat(res.get("challengeId").asText()).isNotBlank();
        assertThat(res.get("emailHint").asText()).isEqualTo("t***@test.com");
        assertThat(lastCode()).matches("\\d{6}");
    }

    @Test
    void wrongPasswordStillFails_andSendsNoEmail() throws Exception {
        register("tf-b@test.com");
        call(post("/api/auth/login"), null, """
                {"identifier":"tf-b@test.com","password":"nope-nope"}""", 401);
        Mockito.verify(mailer, Mockito.never()).send(any(), any(), anyLong());
    }

    @Test
    void correctCode_givesTokenThatWorks() throws Exception {
        register("tf-c@test.com");
        String challenge = login("tf-c@test.com", "password123", null).get("challengeId").asText();

        JsonNode done = verify(challenge, lastCode(), false, 200);

        assertThat(done.get("twoFactorRequired").asBoolean()).isFalse();
        assertThat(done.get("user").get("email").asText()).isEqualTo("tf-c@test.com");
        assertThat(done.get("deviceToken").isNull()).isTrue();
        String token = done.get("token").asText();
        assertThat(call(get("/api/auth/me"), token, null, 200).get("email").asText()).isEqualTo("tf-c@test.com");

        // The code works once only
        verify(challenge, lastCode(), false, 401);
    }

    @Test
    void wrongCodes_countDown_andFiveLockTheAccountForThirtyMinutes() throws Exception {
        register("tf-d@test.com");
        String challenge = login("tf-d@test.com", "password123", null).get("challengeId").asText();
        String right = lastCode();
        String wrong = otherThan(right);

        for (int left = 4; left >= 1; left--) {
            JsonNode err = verify(challenge, wrong, false, 400);
            assertThat(err.get("detail").asText()).contains(left + (left == 1 ? " try" : " tries"));
        }
        // Fifth wrong guess locks the account
        JsonNode locked = verify(challenge, wrong, false, 429);
        assertThat(locked.get("detail").asText()).contains("Too many wrong codes").contains("30 minutes");
        // Even the right code no longer works
        verify(challenge, right, false, 429);
        // ...asking for a new code is refused too, by resend and by logging in again
        call(post("/api/auth/login/resend"), null, """
                {"challengeId":"%s"}""".formatted(challenge), 429);
        call(post("/api/auth/login"), null, """
                {"identifier":"tf-d@test.com","password":"password123"}""", 429);
        Mockito.verify(mailer, Mockito.times(1)).send(any(), any(), anyLong());

        // Still locked after 29 minutes, free again after 30
        clock.advance(Duration.ofMinutes(29));
        call(post("/api/auth/login"), null, """
                {"identifier":"tf-d@test.com","password":"password123"}""", 429);
        clock.advance(Duration.ofMinutes(2));
        String again = login("tf-d@test.com", "password123", null).get("challengeId").asText();
        assertThat(again).isNotEqualTo(challenge);
        verify(again, lastCode(), false, 200);
    }

    @Test
    void lockCannotBeBypassedByWaitingForTheCodeToExpire() throws Exception {
        register("tf-l@test.com");
        String challenge = login("tf-l@test.com", "password123", null).get("challengeId").asText();
        String wrong = otherThan(lastCode());
        for (int i = 0; i < 4; i++) verify(challenge, wrong, false, 400);
        verify(challenge, wrong, false, 429);

        // The 10-minute code has expired, the 30-minute lock has not
        clock.advance(Duration.ofMinutes(11));
        verify(challenge, wrong, false, 429);
        call(post("/api/auth/login"), null, """
                {"identifier":"tf-l@test.com","password":"password123"}""", 429);
        Mockito.verify(mailer, Mockito.times(1)).send(any(), any(), anyLong());
    }

    @Test
    void loggingInAgainWithinAMinute_reusesTheCodeAndSendsNoSecondEmail() throws Exception {
        register("tf-m@test.com");
        String first = login("tf-m@test.com", "password123", null).get("challengeId").asText();
        String second = login("tf-m@test.com", "password123", null).get("challengeId").asText();

        assertThat(second).isEqualTo(first);
        Mockito.verify(mailer, Mockito.times(1)).send(any(), any(), anyLong());
        verify(first, lastCode(), false, 200);
    }

    @Test
    void wrongGuessesAreKept_whenAskingForANewCodeOrLoggingInAgain() throws Exception {
        register("tf-n@test.com");
        String challenge = login("tf-n@test.com", "password123", null).get("challengeId").asText();
        String wrong = otherThan(lastCode());
        for (int i = 0; i < 3; i++) verify(challenge, wrong, false, 400);

        // After the resend delay a login sends a fresh code on the same challenge
        clock.advance(Duration.ofSeconds(61));
        String again = login("tf-n@test.com", "password123", null).get("challengeId").asText();
        assertThat(again).isEqualTo(challenge);
        Mockito.verify(mailer, Mockito.times(2)).send(any(), any(), anyLong());

        // ...but the three wrong guesses still count: one more is allowed, the next locks
        String wrongNow = otherThan(lastCode());
        JsonNode err = verify(challenge, wrongNow, false, 400);
        assertThat(err.get("detail").asText()).contains("1 try");
        verify(challenge, wrongNow, false, 429);

        // Asking for a new code with resend doesn't reset them either (new account, same idea)
        register("tf-o@test.com");
        String c2 = login("tf-o@test.com", "password123", null).get("challengeId").asText();
        String w2 = otherThan(lastCode());
        for (int i = 0; i < 4; i++) verify(c2, w2, false, 400);
        clock.advance(Duration.ofSeconds(61));
        call(post("/api/auth/login/resend"), null, """
                {"challengeId":"%s"}""".formatted(c2), 204);
        verify(c2, otherThan(lastCode()), false, 429);
    }

    @Test
    void expiredCode_isRejected() throws Exception {
        register("tf-e@test.com");
        String challenge = login("tf-e@test.com", "password123", null).get("challengeId").asText();
        String code = lastCode();

        clock.advance(Duration.ofMinutes(11));

        verify(challenge, code, false, 401);
    }

    @Test
    void unknownChallenge_isRejected() throws Exception {
        verify("00000000-0000-0000-0000-000000000000", "123456", false, 401);
    }

    @Test
    void resend_isBlockedForAMinute_thenSendsANewWorkingCode() throws Exception {
        register("tf-f@test.com");
        String challenge = login("tf-f@test.com", "password123", null).get("challengeId").asText();

        call(post("/api/auth/login/resend"), null, """
                {"challengeId":"%s"}""".formatted(challenge), 429);
        Mockito.verify(mailer, Mockito.times(1)).send(any(), any(), anyLong());

        clock.advance(Duration.ofSeconds(61));
        call(post("/api/auth/login/resend"), null, """
                {"challengeId":"%s"}""".formatted(challenge), 204);
        Mockito.verify(mailer, Mockito.times(2)).send(any(), any(), anyLong());

        verify(challenge, lastCode(), false, 200);
    }

    @Test
    void trustedDevice_skipsTheCode_butOnlyForThatUser() throws Exception {
        register("tf-g@test.com");
        register("tf-h@test.com");

        String challenge = login("tf-g@test.com", "password123", null).get("challengeId").asText();
        JsonNode done = verify(challenge, lastCode(), true, 200);
        String device = done.get("deviceToken").asText();
        assertThat(device).isNotBlank();

        // Same user, trusted device: straight in, no email
        Mockito.clearInvocations(mailer);
        JsonNode direct = login("tf-g@test.com", "password123", device);
        assertThat(direct.get("twoFactorRequired").asBoolean()).isFalse();
        assertThat(direct.get("token").asText()).isNotBlank();
        Mockito.verify(mailer, Mockito.never()).send(any(), any(), anyLong());

        // Someone else's device token does not help another account
        assertThat(login("tf-h@test.com", "password123", device).get("twoFactorRequired").asBoolean()).isTrue();
        // A made-up token does not help
        assertThat(login("tf-g@test.com", "password123", "not-a-real-token").get("twoFactorRequired").asBoolean()).isTrue();
        // A trusted device never skips the password
        call(post("/api/auth/login"), null, """
                {"identifier":"tf-g@test.com","password":"wrong-pass","deviceToken":"%s"}""".formatted(device), 401);
    }

    @Test
    void trustedDevice_expiresAfterThirtyDays() throws Exception {
        register("tf-i@test.com");
        String challenge = login("tf-i@test.com", "password123", null).get("challengeId").asText();
        String device = verify(challenge, lastCode(), true, 200).get("deviceToken").asText();

        clock.advance(Duration.ofDays(29));
        assertThat(login("tf-i@test.com", "password123", device).get("twoFactorRequired").asBoolean()).isFalse();

        clock.advance(Duration.ofDays(2));
        assertThat(login("tf-i@test.com", "password123", device).get("twoFactorRequired").asBoolean()).isTrue();
    }

    @Test
    void changingPassword_forgetsTrustedDevices() throws Exception {
        register("tf-j@test.com");
        String challenge = login("tf-j@test.com", "password123", null).get("challengeId").asText();
        JsonNode done = verify(challenge, lastCode(), true, 200);
        String device = done.get("deviceToken").asText();
        String token = done.get("token").asText();

        call(post("/api/auth/password"), token, """
                {"currentPassword":"password123","newPassword":"new-password-456"}""", 200);

        assertThat(login("tf-j@test.com", "new-password-456", device).get("twoFactorRequired").asBoolean()).isTrue();
    }

    @Test
    void register_stillReturnsATokenDirectly() throws Exception {
        JsonNode res = register("tf-k@test.com");

        assertThat(res.get("token").asText()).isNotBlank();
        assertThat(res.get("twoFactorRequired").asBoolean()).isFalse();
        Mockito.verify(mailer, Mockito.never()).send(any(), any(), anyLong());
    }

    // ---------- helpers ----------

    private JsonNode register(String email) throws Exception {
        return call(post("/api/auth/register"), null, """
                {"email":"%s","password":"password123","fullName":"Test","role":"CUSTOMER"}""".formatted(email), 201);
    }

    private JsonNode login(String id, String password, String deviceToken) throws Exception {
        String device = deviceToken == null ? "null" : "\"" + deviceToken + "\"";
        return call(post("/api/auth/login"), null, """
                {"identifier":"%s","password":"%s","deviceToken":%s}""".formatted(id, password, device), 200);
    }

    private JsonNode verify(String challengeId, String code, boolean trust, int expected) throws Exception {
        return call(post("/api/auth/login/verify"), null, """
                {"challengeId":"%s","code":"%s","trustDevice":%s}""".formatted(challengeId, code, trust), expected);
    }

    /** A 6-digit code that is not this one. */
    private static String otherThan(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    /** The code in the most recent email. */
    private String lastCode() {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        Mockito.verify(mailer, Mockito.atLeastOnce()).send(any(), code.capture(), anyLong());
        return code.getAllValues().get(code.getAllValues().size() - 1);
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, String body, int expected) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        String res = mvc.perform(req).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return res.isEmpty() ? null : json.readTree(res);
    }
}
