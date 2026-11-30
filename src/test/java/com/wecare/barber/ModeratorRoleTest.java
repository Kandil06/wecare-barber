package com.wecare.barber;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Moderators check IDs, handle reported reviews and ban accounts, but can't touch anything else admin-only. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class ModeratorRoleTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;

    @Test
    void moderatorChecksIds_andSeesReportedReviews() throws Exception {
        String mod = moderator("mod-a@test.com");

        String owner1 = register("mod-owner-a1@test.com", "SHOP_OWNER");
        call(get("/api/auth/me"), owner1, null, 200);
        String owner2 = register("mod-owner-a2@test.com", "SHOP_OWNER");

        long v1 = verificationIdFor(mod, "mod-owner-a1@test.com");
        long v2 = verificationIdFor(mod, "mod-owner-a2@test.com");

        JsonNode approved = call(post("/api/admin/verifications/" + v1 + "/approve"), mod, null, 200);
        assertThat(approved.get("status").asText()).isEqualTo("APPROVED");
        JsonNode rejected = call(post("/api/admin/verifications/" + v2 + "/reject"), mod, """
                {"reason":"Photo is blurry"}""", 200);
        assertThat(rejected.get("status").asText()).isEqualTo("REJECTED");

        assertThat(call(get("/api/admin/verifications?status=APPROVED"), mod, null, 200))
                .anySatisfy(v -> assertThat(v.get("email").asText()).isEqualTo("mod-owner-a1@test.com"));
        assertThat(call(get("/api/admin/verifications?status=REJECTED"), mod, null, 200))
                .anySatisfy(v -> assertThat(v.get("email").asText()).isEqualTo("mod-owner-a2@test.com"));

        call(get("/api/admin/reviews/reported"), mod, null, 200);
    }

    @Test
    void moderatorListsAndSearchesAccounts() throws Exception {
        String mod = moderator("mod-b@test.com");
        register("mod-search-target@test.com", "CUSTOMER");

        JsonNode all = call(get("/api/admin/users"), mod, null, 200);
        assertThat(all.isArray()).isTrue();
        assertThat(all.size()).isGreaterThan(0);

        JsonNode found = call(get("/api/admin/users?q=mod-search-target"), mod, null, 200);
        assertThat(found).hasSize(1);
        JsonNode acc = found.get(0);
        assertThat(acc.get("email").asText()).isEqualTo("mod-search-target@test.com");
        assertThat(acc.get("role").asText()).isEqualTo("CUSTOMER");
        assertThat(acc.has("bannedAt")).isTrue();
        assertThat(acc.get("bannedAt").isNull()).isTrue();

        // Searching is case-insensitive
        assertThat(call(get("/api/admin/users?q=MOD-SEARCH-TARGET"), mod, null, 200)).hasSize(1);
    }

    @Test
    void moderatorBansAndUnbansCustomerAndOwner() throws Exception {
        String mod = moderator("mod-c@test.com");

        // Customer
        String customer = register("mod-ban-cust@test.com", "CUSTOMER");
        long customerId = me(customer);
        call(post("/api/admin/users/" + customerId + "/ban"), mod, """
                {}""", 400);
        call(post("/api/admin/users/" + customerId + "/ban"), mod, """
                {"reason":""}""", 400);
        call(post("/api/admin/users/" + customerId + "/ban"), mod, null, 400);

        JsonNode banned = call(post("/api/admin/users/" + customerId + "/ban"), mod, """
                {"reason":"Spam bookings"}""", 200);
        assertThat(banned.get("bannedAt").isNull()).isFalse();
        assertThat(banned.get("banReason").asText()).isEqualTo("Spam bookings");

        call(get("/api/auth/me"), customer, null, 401);
        call(post("/api/auth/login"), null, """
                {"identifier":"mod-ban-cust@test.com","password":"password123"}""", 403);
        call(post("/api/admin/users/" + customerId + "/ban"), mod, """
                {"reason":"Again"}""", 409);

        JsonNode bannedList = call(get("/api/admin/users?banned=true"), mod, null, 200);
        assertThat(bannedList).anySatisfy(a -> assertThat(a.get("id").asLong()).isEqualTo(customerId));

        JsonNode unbanned = call(post("/api/admin/users/" + customerId + "/unban"), mod, null, 200);
        assertThat(unbanned.get("bannedAt").isNull()).isTrue();
        call(post("/api/admin/users/" + customerId + "/unban"), mod, null, 409);
        String fresh = login("mod-ban-cust@test.com");
        call(get("/api/auth/me"), fresh, null, 200);

        // Shop owner: banning hides the shop, unbanning brings it back
        String owner = register("mod-ban-owner@test.com", "SHOP_OWNER");
        long ownerId = me(owner);
        call(post("/api/admin/verifications/" + verificationIdFor(mod, "mod-ban-owner@test.com") + "/approve"), mod, null, 200);
        long shopId = call(post("/api/owner/shops"), owner, """
                {"name":"Moderation Test Shop","shopType":"MEN","phone":"01012345678","city":"Cairo",
                 "latitude":30.0444,"longitude":31.2357,"chairs":1}""", 201).get("id").asLong();
        call(get("/api/shops/" + shopId), null, null, 200);

        call(post("/api/admin/users/" + ownerId + "/ban"), mod, """
                {"reason":"Fake shop"}""", 200);
        call(get("/api/shops/" + shopId), null, null, 404);
        call(post("/api/auth/login"), null, """
                {"identifier":"mod-ban-owner@test.com","password":"password123"}""", 403);

        call(post("/api/admin/users/" + ownerId + "/unban"), mod, null, 200);
        call(get("/api/shops/" + shopId), null, null, 200);
        login("mod-ban-owner@test.com");

        // Unknown account
        call(post("/api/admin/users/99999999/ban"), mod, """
                {"reason":"Nobody"}""", 404);
    }

    @Test
    void moderatorIsBlockedFromAdminOnlyAndOwnerEndpoints() throws Exception {
        String mod = moderator("mod-d@test.com");
        String target = register("mod-d-target@test.com", "CUSTOMER");
        long targetId = me(target);

        call(patch("/api/admin/shops/1/featured?value=true"), mod, null, 403);
        call(patch("/api/admin/users/" + targetId + "/role?role=MODERATOR"), mod, null, 403);
        call(get("/api/owner/shops"), mod, null, 403);
        call(post("/api/owner/shops"), mod, """
                {"name":"Nope","shopType":"MEN","phone":"01012345678","city":"Cairo","latitude":30.0,"longitude":31.0,"chairs":1}""", 403);
    }

    @Test
    void moderatorCannotBanAdminsOtherModeratorsOrSelf() throws Exception {
        String mod = moderator("mod-e@test.com");
        long modId = me(mod);
        String other = moderator("mod-e2@test.com");
        long otherId = me(other);
        long adminId = me(adminToken());

        call(post("/api/admin/users/" + adminId + "/ban"), mod, """
                {"reason":"Trying it"}""", 403);
        call(post("/api/admin/users/" + otherId + "/ban"), mod, """
                {"reason":"Trying it"}""", 403);
        call(post("/api/admin/users/" + modId + "/ban"), mod, """
                {"reason":"Trying it"}""", 400);

        // An admin can ban and unban a moderator
        String admin = adminToken();
        call(post("/api/admin/users/" + otherId + "/ban"), admin, """
                {"reason":"Abused the role"}""", 200);
        call(get("/api/auth/me"), other, null, 401);
        call(post("/api/admin/users/" + otherId + "/unban"), mod, null, 403);
        call(post("/api/admin/users/" + otherId + "/unban"), admin, null, 200);
    }

    @Test
    void nobodyCanSignUpAsModerator() throws Exception {
        call(post("/api/auth/register"), null, """
                {"email":"mod-self@test.com","password":"password123","fullName":"Test","role":"MODERATOR"}""", 400);
        call(post("/api/auth/register"), null, """
                {"email":"mod-self2@test.com","password":"password123","fullName":"Test","role":"ADMIN"}""", 400);
    }

    @Test
    void roleChangeOnlySwitchesBetweenCustomerAndModerator() throws Exception {
        String admin = adminToken();
        String owner = register("mod-role-owner@test.com", "SHOP_OWNER");
        call(patch("/api/admin/users/" + me(owner) + "/role?role=MODERATOR"), admin, null, 400);
        String cust = register("mod-role-cust@test.com", "CUSTOMER");
        long custId = me(cust);
        call(patch("/api/admin/users/" + custId + "/role?role=ADMIN"), admin, null, 400);
        JsonNode promoted = call(patch("/api/admin/users/" + custId + "/role?role=MODERATOR"), admin, null, 200);
        assertThat(promoted.get("role").asText()).isEqualTo("MODERATOR");
        JsonNode demoted = call(patch("/api/admin/users/" + custId + "/role?role=CUSTOMER"), admin, null, 200);
        assertThat(demoted.get("role").asText()).isEqualTo("CUSTOMER");
        call(get("/api/admin/users"), login("mod-role-cust@test.com"), null, 403);
    }

    // ---------- helpers ----------

    /** Registers a customer, has the admin promote it, then logs in again so the token carries the new role. */
    private String moderator(String email) throws Exception {
        String token = register(email, "CUSTOMER");
        JsonNode res = call(patch("/api/admin/users/" + me(token) + "/role?role=MODERATOR"), adminToken(), null, 200);
        assertThat(res.get("role").asText()).isEqualTo("MODERATOR");
        String mod = login(email);
        assertThat(call(get("/api/auth/me"), mod, null, 200).get("role").asText()).isEqualTo("MODERATOR");
        return mod;
    }

    private long me(String token) throws Exception {
        return call(get("/api/auth/me"), token, null, 200).get("id").asLong();
    }

    private long verificationIdFor(String token, String email) throws Exception {
        for (JsonNode v : call(get("/api/admin/verifications"), token, null, 200)) {
            if (v.get("email").asText().equals(email)) return v.get("id").asLong();
        }
        throw new AssertionError("No pending verification for " + email);
    }

    private static MockMultipartFile idPhoto(String part) {
        return new MockMultipartFile(part, part + ".jpg", "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3});
    }

    private String adminToken() throws Exception {
        return login("admin@wecare.app");
    }

    private String login(String identifier) throws Exception {
        return call(post("/api/auth/login"), null, """
                {"identifier":"%s","password":"password123"}""".formatted(identifier), 200).get("token").asText();
    }

    /** Barber sign-up: account, location and ID in one multipart form. The ID then waits for a moderator. */
    private String registerOwner(String email) throws Exception {
        String res = mvc.perform(multipart("/api/auth/register/owner").file(idPhoto("front")).file(idPhoto("back"))
                        .param("email", email).param("password", "password123").param("fullName", "Test")
                        .param("city", "Cairo").param("area", "Zamalek").param("address", "12 Brazil St")
                        .param("latitude", "30.0626").param("longitude", "31.2197")
                        .param("idNumber", "2900 1011 234567"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(res).get("token").asText();
    }

    private String register(String email, String role) throws Exception {
        if ("SHOP_OWNER".equals(role)) return registerOwner(email);
        return call(post("/api/auth/register"), null, """
                {"email":"%s","password":"password123","fullName":"Test","role":"%s"}""".formatted(email, role), 201)
                .get("token").asText();
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, String body, int expected) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        String res = mvc.perform(req).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return res.isEmpty() ? null : json.readTree(res);
    }
}
