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
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "Forgot password": an emailed code sets a new password, without saying which addresses have accounts. */
@SpringBootTest(properties = {"app.two-factor.enabled=true", "app.two-factor.log-codes=true"})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class PasswordResetTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean LoginCodeMailer mailer;

    @BeforeEach
    void freshMailbox() {
        Mockito.clearInvocations(mailer);
    }

    @Test
    void fullReset_thenLoginWorksWithTheNewPasswordOnly() throws Exception {
        register("pr-a@test.com");
        JsonNode started = forgot("PR-A@Test.com");
        assertThat(started.get("twoFactorRequired").asBoolean()).isTrue();
        assertThat(started.get("emailHint").asText()).isEqualTo("p***@test.com");
        String challenge = started.get("challengeId").asText();
        Mockito.verify(mailer).sendPasswordResetCode(eq("pr-a@test.com"), anyString(), eq(10L));

        JsonNode done = reset(challenge, lastResetCode(), "brand-new-pass", false, 200);
        assertThat(done.get("token").asText()).isNotBlank();
        assertThat(done.get("user").get("email").asText()).isEqualTo("pr-a@test.com");
        assertThat(done.get("deviceToken").isNull()).isTrue();
        assertThat(call(get("/api/auth/me"), done.get("token").asText(), null, 200).get("email").asText())
                .isEqualTo("pr-a@test.com");

        // The code works once only
        reset(challenge, lastResetCode(), "another-pass-1", false, 401);

        call(post("/api/auth/login"), null, """
                {"identifier":"pr-a@test.com","password":"password123"}""", 401);
        JsonNode login = call(post("/api/auth/login"), null, """
                {"identifier":"pr-a@test.com","password":"brand-new-pass"}""", 200);
        assertThat(login.get("twoFactorRequired").asBoolean()).isTrue(); // the login code is still asked
    }

    @Test
    void unknownEmail_looksTheSame_butSendsNoMail() throws Exception {
        JsonNode res = forgot("nobody-here@test.com");
        assertThat(res.get("twoFactorRequired").asBoolean()).isTrue();
        assertThat(res.get("challengeId").asText()).hasSize(36);
        assertThat(res.get("emailHint").asText()).isEqualTo("n***@test.com");
        Mockito.verify(mailer, Mockito.never()).sendPasswordResetCode(any(), any(), anyLong());

        // Resending for the made-up id answers like a real one, and still sends nothing
        call(post("/api/auth/password/forgot/resend"), null, """
                {"challengeId":"%s"}""".formatted(res.get("challengeId").asText()), 204);
        Mockito.verify(mailer, Mockito.never()).sendPasswordResetCode(any(), any(), anyLong());

        reset(res.get("challengeId").asText(), "123456", "brand-new-pass", false, 401);
    }

    @Test
    void fiveWrongCodes_lockTheReset() throws Exception {
        register("pr-b@test.com");
        String challenge = forgot("pr-b@test.com").get("challengeId").asText();
        String right = lastResetCode();
        String wrong = right.equals("000000") ? "000001" : "000000";

        for (int left = 4; left >= 1; left--) {
            JsonNode err = reset(challenge, wrong, "brand-new-pass", false, 400);
            assertThat(err.get("detail").asText()).contains(left + (left == 1 ? " try" : " tries"));
        }
        JsonNode locked = reset(challenge, wrong, "brand-new-pass", false, 429);
        assertThat(locked.get("detail").asText()).contains("Too many wrong codes");
        // Even the right code no longer works, and no new code can be asked for
        reset(challenge, right, "brand-new-pass", false, 429);
        call(post("/api/auth/password/forgot"), null, """
                {"email":"pr-b@test.com"}""", 429);
        Mockito.verify(mailer, Mockito.times(1)).sendPasswordResetCode(any(), any(), anyLong());

        // The old password still works
        call(post("/api/auth/login"), null, """
                {"identifier":"pr-b@test.com","password":"password123"}""", 200);
    }

    @Test
    void resetChallenge_cannotBeUsedToLogIn() throws Exception {
        register("pr-c@test.com");
        String challenge = forgot("pr-c@test.com").get("challengeId").asText();
        String code = lastResetCode();

        call(post("/api/auth/login/verify"), null, """
                {"challengeId":"%s","code":"%s","trustDevice":false}""".formatted(challenge, code), 401);
        call(post("/api/auth/register/verify"), null, """
                {"challengeId":"%s","code":"%s","trustDevice":false}""".formatted(challenge, code), 401);

        // ...and the reset itself is unaffected
        reset(challenge, code, "brand-new-pass", false, 200);
    }

    @Test
    void reset_forgetsTrustedDevices_andCanTrustThisOne() throws Exception {
        register("pr-d@test.com");
        // Trust a device through a normal 2FA login
        String login = call(post("/api/auth/login"), null, """
                {"identifier":"pr-d@test.com","password":"password123"}""", 200).get("challengeId").asText();
        String device = call(post("/api/auth/login/verify"), null, """
                {"challengeId":"%s","code":"%s","trustDevice":true}""".formatted(login, lastLoginCode()), 200)
                .get("deviceToken").asText();
        assertThat(loginWithDevice("pr-d@test.com", "password123", device).get("twoFactorRequired").asBoolean()).isFalse();

        String challenge = forgot("pr-d@test.com").get("challengeId").asText();
        String newDevice = reset(challenge, lastResetCode(), "brand-new-pass", true, 200).get("deviceToken").asText();
        assertThat(newDevice).isNotBlank();

        // The old trusted device must enter a code again; the one trusted during the reset doesn't
        assertThat(loginWithDevice("pr-d@test.com", "brand-new-pass", device).get("twoFactorRequired").asBoolean()).isTrue();
        assertThat(loginWithDevice("pr-d@test.com", "brand-new-pass", newDevice).get("twoFactorRequired").asBoolean()).isFalse();
    }

    @Test
    void askingAgainWithinAMinute_reusesTheResetAndSendsNoSecondEmail() throws Exception {
        register("pr-e@test.com");
        String first = forgot("pr-e@test.com").get("challengeId").asText();
        String second = forgot("pr-e@test.com").get("challengeId").asText();
        assertThat(second).isEqualTo(first);
        Mockito.verify(mailer, Mockito.times(1)).sendPasswordResetCode(any(), any(), anyLong());
        call(post("/api/auth/password/forgot/resend"), null, """
                {"challengeId":"%s"}""".formatted(first), 429);
    }

    @Test
    void shortNewPassword_isRejected() throws Exception {
        register("pr-f@test.com");
        String challenge = forgot("pr-f@test.com").get("challengeId").asText();
        reset(challenge, lastResetCode(), "short", false, 400);
    }

    // ---------- helpers ----------

    private void register(String email) throws Exception {
        call(post("/api/auth/register"), null, """
                {"email":"%s","password":"password123","fullName":"Test","role":"CUSTOMER"}""".formatted(email), 201);
    }

    private JsonNode forgot(String email) throws Exception {
        return call(post("/api/auth/password/forgot"), null, """
                {"email":"%s"}""".formatted(email), 200);
    }

    private JsonNode reset(String challengeId, String code, String newPassword, boolean trust, int expected) throws Exception {
        return call(post("/api/auth/password/reset"), null, """
                {"challengeId":"%s","code":"%s","newPassword":"%s","trustDevice":%s}"""
                .formatted(challengeId, code, newPassword, trust), expected);
    }

    private JsonNode loginWithDevice(String id, String password, String device) throws Exception {
        return call(post("/api/auth/login"), null, """
                {"identifier":"%s","password":"%s","deviceToken":"%s"}""".formatted(id, password, device), 200);
    }

    private String lastResetCode() {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        Mockito.verify(mailer, Mockito.atLeastOnce()).sendPasswordResetCode(any(), code.capture(), anyLong());
        return code.getAllValues().get(code.getAllValues().size() - 1);
    }

    private String lastLoginCode() {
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
