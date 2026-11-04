package com.wecare.barber;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wecare.barber.domain.Role;
import com.wecare.barber.domain.User;
import com.wecare.barber.repo.UserRepository;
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
import org.springframework.mock.web.MockMultipartFile;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Email check at sign-up: no account until the emailed code is typed in. Turned on here, off for the other tests. */
@SpringBootTest(properties = {
        "app.two-factor.enabled=true",
        "app.two-factor.verify-signup=true",
        "app.two-factor.log-codes=true",
        "app.two-factor.exempt-emails=signup-exempt@test.com"})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class SignupVerificationTest {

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
    @Autowired UserRepository users;
    @MockitoBean LoginCodeMailer mailer;

    @BeforeEach
    void freshClockAndMailbox() {
        clock.reset();
        Mockito.clearInvocations(mailer);
    }

    @Test
    void register_sendsACode_andCreatesNoAccountYet() throws Exception {
        JsonNode res = register("signup-a@test.com", "Ahmed", null, null, 201);

        assertThat(res.get("twoFactorRequired").asBoolean()).isTrue();
        assertThat(res.get("token").isNull()).isTrue();
        assertThat(res.get("user").isNull()).isTrue();
        assertThat(res.get("challengeId").asText()).isNotBlank();
        assertThat(res.get("emailHint").asText()).isEqualTo("s***@test.com");
        Mockito.verify(mailer).sendSignupCode(eq("signup-a@test.com"), any(), anyLong());
        assertThat(lastCode()).matches("\\d{6}");

        // Nothing was created: the password doesn't log anyone in
        call(post("/api/auth/login"), null, """
                {"identifier":"signup-a@test.com","password":"password123"}""", 401);
        assertThat(users.existsByEmailIgnoreCase("signup-a@test.com")).isFalse();
    }

    @Test
    void barberSignup_keepsLocationAndIdUntilTheCode_thenTheyGoToTheModerators() throws Exception {
        String res = mvc.perform(multipart("/api/auth/register/owner")
                        .file(new MockMultipartFile("front", "front.jpg", "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, 1}))
                        .param("email", "signup-owner@test.com").param("password", "password123").param("fullName", "Barber")
                        .param("city", "Alexandria").param("address", "5 Corniche Rd").param("idNumber", "29001011234567"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        JsonNode pending = json.readTree(res);
        assertThat(pending.get("twoFactorRequired").asBoolean()).isTrue();
        assertThat(users.existsByEmailIgnoreCase("signup-owner@test.com")).isFalse();

        JsonNode done = verify(pending.get("challengeId").asText(), lastCode(), false, 200);
        assertThat(done.get("user").get("role").asText()).isEqualTo("SHOP_OWNER");
        assertThat(done.get("user").get("verificationStatus").asText()).isEqualTo("PENDING");
        assertThat(done.get("user").get("location").get("city").asText()).isEqualTo("Alexandria");
        String token = done.get("token").asText();
        call(get("/api/owner/shops"), token, null, 403);
        assertThat(call(get("/api/owner/verification"), token, null, 200).get("status").asText()).isEqualTo("PENDING");
    }

    @Test
    void existingEmail_isRefusedRightAway_withoutSendingAnything() throws Exception {
        // The ordinary validation still comes first (an address that is already an account)
        users.save(new User("signup-taken@test.com", "x", "Old", null, "signuptaken", Role.CUSTOMER));

        register("signup-taken@test.com", "New", null, null, 409);

        Mockito.verify(mailer, Mockito.never()).sendSignupCode(any(), any(), anyLong());
    }

    @Test
    void rightCode_createsTheAccount_andTokenWorks() throws Exception {
        String challenge = register("signup-b@test.com", "Bassem", null, null, 201).get("challengeId").asText();

        JsonNode done = verify(challenge, lastCode(), false, 200);

        assertThat(done.get("twoFactorRequired").asBoolean()).isFalse();
        assertThat(done.get("user").get("email").asText()).isEqualTo("signup-b@test.com");
        assertThat(done.get("user").get("fullName").asText()).isEqualTo("Bassem");
        assertThat(done.get("deviceToken").isNull()).isTrue();
        String token = done.get("token").asText();
        assertThat(call(get("/api/auth/me"), token, null, 200).get("email").asText()).isEqualTo("signup-b@test.com");
        assertThat(users.existsByEmailIgnoreCase("signup-b@test.com")).isTrue();

        // The code works once only
        verify(challenge, lastCode(), false, 401);
        // Logging in afterwards, from a device that wasn't trusted, asks for a login code
        JsonNode next = login("signup-b@test.com", null);
        assertThat(next.get("twoFactorRequired").asBoolean()).isTrue();
        assertThat(next.get("token").isNull()).isTrue();
    }

    @Test
    void trustDevice_atSignup_skipsTheLoginCodeLater() throws Exception {
        String challenge = register("signup-c@test.com", "Cairo", null, null, 201).get("challengeId").asText();

        String device = verify(challenge, lastCode(), true, 200).get("deviceToken").asText();

        assertThat(device).isNotBlank();
        JsonNode direct = login("signup-c@test.com", device);
        assertThat(direct.get("twoFactorRequired").asBoolean()).isFalse();
        assertThat(direct.get("token").asText()).isNotBlank();
    }

    @Test
    void wrongCodes_countDown_andFiveLockTheAddressForThirtyMinutes() throws Exception {
        String challenge = register("signup-d@test.com", "Dina", null, null, 201).get("challengeId").asText();
        String right = lastCode();
        String wrong = otherThan(right);

        for (int left = 4; left >= 1; left--) {
            JsonNode err = verify(challenge, wrong, false, 400);
            assertThat(err.get("detail").asText()).contains(left + (left == 1 ? " try" : " tries"));
        }
        JsonNode locked = verify(challenge, wrong, false, 429);
        assertThat(locked.get("detail").asText()).contains("Too many wrong codes").contains("30 minutes");
        // The right code no longer works, resend is refused, and signing up again with the same email is refused
        verify(challenge, right, false, 429);
        call(post("/api/auth/register/resend"), null, """
                {"challengeId":"%s"}""".formatted(challenge), 429);
        register("signup-d@test.com", "Dina", null, null, 429);
        Mockito.verify(mailer, Mockito.times(1)).sendSignupCode(any(), any(), anyLong());
        assertThat(users.existsByEmailIgnoreCase("signup-d@test.com")).isFalse();

        // Still locked after the 10-minute code has expired, and after 29 minutes
        clock.advance(Duration.ofMinutes(29));
        register("signup-d@test.com", "Dina", null, null, 429);
        // Free again after 30
        clock.advance(Duration.ofMinutes(2));
        String again = register("signup-d@test.com", "Dina", null, null, 201).get("challengeId").asText();
        assertThat(again).isNotEqualTo(challenge);
        verify(again, lastCode(), false, 200);
    }

    @Test
    void wrongGuessesAreKept_whenSigningUpAgainForANewCode() throws Exception {
        String challenge = register("signup-g@test.com", "Gamal", null, null, 201).get("challengeId").asText();
        String wrong = otherThan(lastCode());
        for (int i = 0; i < 3; i++) verify(challenge, wrong, false, 400);

        // After the resend delay, signing up again sends a fresh code on the same pending sign-up
        clock.advance(Duration.ofSeconds(61));
        String again = register("signup-g@test.com", "Gamal", null, null, 201).get("challengeId").asText();
        assertThat(again).isEqualTo(challenge);
        Mockito.verify(mailer, Mockito.times(2)).sendSignupCode(any(), any(), anyLong());

        // The three wrong guesses still count: one more is allowed, the next locks
        String wrongNow = otherThan(lastCode());
        assertThat(verify(challenge, wrongNow, false, 400).get("detail").asText()).contains("1 try");
        verify(challenge, wrongNow, false, 429);
    }

    @Test
    void signingUpAgainWhilePending_replacesTheDetails_andSendsNoSecondEmailWithinAMinute() throws Exception {
        String first = register("signup-h@test.com", "Typo Name", "010 1111 0001", null, 201).get("challengeId").asText();
        String second = register("signup-h@test.com", "Correct Name", "010 1111 0002", null, 201).get("challengeId").asText();

        assertThat(second).isEqualTo(first);
        Mockito.verify(mailer, Mockito.times(1)).sendSignupCode(any(), any(), anyLong());

        JsonNode done = verify(first, lastCode(), false, 200);
        assertThat(done.get("user").get("fullName").asText()).isEqualTo("Correct Name");
        assertThat(done.get("user").get("phone").asText()).isEqualTo("+201011110002");
    }

    @Test
    void emailTakenBeforeTheCodeIsTyped_isRefusedWithConflict() throws Exception {
        String challenge = register("signup-e@test.com", "Eman", null, null, 201).get("challengeId").asText();
        users.save(new User("signup-e@test.com", "x", "Someone else", null, "someoneelse", Role.CUSTOMER));

        JsonNode err = verify(challenge, lastCode(), false, 409);

        assertThat(err.get("detail").asText()).contains("Email already registered");
        assertThat(users.findByEmailIgnoreCase("signup-e@test.com").orElseThrow().getFullName()).isEqualTo("Someone else");
    }

    @Test
    void usernameTakenBeforeTheCodeIsTyped_isRefusedWithConflict() throws Exception {
        String challenge = register("signup-i@test.com", "Ibrahim", null, "ibrahimnick", 201).get("challengeId").asText();
        users.save(new User("signup-i-other@test.com", "x", "Other", null, "ibrahimnick", Role.CUSTOMER));

        JsonNode err = verify(challenge, lastCode(), false, 409);

        assertThat(err.get("detail").asText()).contains("Username already registered");
        assertThat(users.existsByEmailIgnoreCase("signup-i@test.com")).isFalse();
    }

    @Test
    void expiredCode_isRejected_andNoAccountExists() throws Exception {
        String challenge = register("signup-j@test.com", "Jana", null, null, 201).get("challengeId").asText();
        String code = lastCode();

        clock.advance(Duration.ofMinutes(11));

        verify(challenge, code, false, 401);
        assertThat(users.existsByEmailIgnoreCase("signup-j@test.com")).isFalse();
        // ...and the person can simply sign up again
        register("signup-j@test.com", "Jana", null, null, 201);
    }

    @Test
    void lockCannotBeBypassedByWaitingForTheCodeToExpire() throws Exception {
        String challenge = register("signup-k@test.com", "Karim", null, null, 201).get("challengeId").asText();
        String wrong = otherThan(lastCode());
        for (int i = 0; i < 4; i++) verify(challenge, wrong, false, 400);
        verify(challenge, wrong, false, 429);

        clock.advance(Duration.ofMinutes(11)); // the 10-minute code has expired, the 30-minute lock has not

        verify(challenge, wrong, false, 429);
        register("signup-k@test.com", "Karim", null, null, 429);
        Mockito.verify(mailer, Mockito.times(1)).sendSignupCode(any(), any(), anyLong());
    }

    @Test
    void unknownChallenge_isRejected() throws Exception {
        verify("00000000-0000-0000-0000-000000000000", "123456", false, 401);
        call(post("/api/auth/register/resend"), null, """
                {"challengeId":"00000000-0000-0000-0000-000000000000"}""", 401);
    }

    @Test
    void resend_isBlockedForAMinute_thenSendsANewWorkingCode() throws Exception {
        String challenge = register("signup-l@test.com", "Laila", null, null, 201).get("challengeId").asText();

        call(post("/api/auth/register/resend"), null, """
                {"challengeId":"%s"}""".formatted(challenge), 429);
        Mockito.verify(mailer, Mockito.times(1)).sendSignupCode(any(), any(), anyLong());

        clock.advance(Duration.ofSeconds(61));
        call(post("/api/auth/register/resend"), null, """
                {"challengeId":"%s"}""".formatted(challenge), 204);
        Mockito.verify(mailer, Mockito.times(2)).sendSignupCode(any(), any(), anyLong());

        verify(challenge, lastCode(), false, 200);
    }

    @Test
    void resend_stopsAfterFiveEmails() throws Exception {
        String challenge = register("signup-m@test.com", "Mona", null, null, 201).get("challengeId").asText();
        for (int i = 0; i < 4; i++) {
            clock.advance(Duration.ofSeconds(61));
            call(post("/api/auth/register/resend"), null, """
                    {"challengeId":"%s"}""".formatted(challenge), 204);
        }
        Mockito.verify(mailer, Mockito.times(5)).sendSignupCode(any(), any(), anyLong());

        clock.advance(Duration.ofSeconds(61));
        call(post("/api/auth/register/resend"), null, """
                {"challengeId":"%s"}""".formatted(challenge), 429);
        Mockito.verify(mailer, Mockito.times(5)).sendSignupCode(any(), any(), anyLong());
    }

    @Test
    void exemptEmail_registersDirectly_withATokenAndNoEmail() throws Exception {
        JsonNode res = register("signup-exempt@test.com", "Reviewer", null, null, 201);

        assertThat(res.get("token").asText()).isNotBlank();
        assertThat(res.get("twoFactorRequired").asBoolean()).isFalse();
        Mockito.verify(mailer, Mockito.never()).sendSignupCode(any(), any(), anyLong());
    }

    @Test
    void adminCannotBeRequestedEvenWithTheCodeFlow() throws Exception {
        call(post("/api/auth/register"), null, """
                {"email":"signup-admin@test.com","password":"password123","fullName":"Sneaky","role":"ADMIN"}""", 400);
        Mockito.verify(mailer, Mockito.never()).sendSignupCode(any(), any(), anyLong());
    }

    // ---------- helpers ----------

    private JsonNode register(String email, String fullName, String phone, String username, int expected) throws Exception {
        String phoneJson = phone == null ? "null" : "\"" + phone + "\"";
        String usernameJson = username == null ? "null" : "\"" + username + "\"";
        return call(post("/api/auth/register"), null, """
                {"email":"%s","password":"password123","fullName":"%s","phone":%s,"username":%s,"role":"CUSTOMER"}"""
                .formatted(email, fullName, phoneJson, usernameJson), expected);
    }

    private JsonNode verify(String challengeId, String code, boolean trust, int expected) throws Exception {
        return call(post("/api/auth/register/verify"), null, """
                {"challengeId":"%s","code":"%s","trustDevice":%s}""".formatted(challengeId, code, trust), expected);
    }

    private JsonNode login(String id, String deviceToken) throws Exception {
        String device = deviceToken == null ? "null" : "\"" + deviceToken + "\"";
        return call(post("/api/auth/login"), null, """
                {"identifier":"%s","password":"password123","deviceToken":%s}""".formatted(id, device), 200);
    }

    /** A 6-digit code that is not this one. */
    private static String otherThan(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    /** The code in the most recent sign-up email. */
    private String lastCode() {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        Mockito.verify(mailer, Mockito.atLeastOnce()).sendSignupCode(any(), code.capture(), anyLong());
        return code.getAllValues().get(code.getAllValues().size() - 1);
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, String body, int expected) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        String res = mvc.perform(req).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return res.isEmpty() ? null : json.readTree(res);
    }
}
