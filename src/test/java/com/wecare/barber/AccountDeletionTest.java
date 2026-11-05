package com.wecare.barber;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wecare.barber.repo.FavoriteRepository;
import com.wecare.barber.repo.IdVerificationRepository;
import com.wecare.barber.repo.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Google Play and the App Store require in-app account deletion; this checks what it actually erases. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AccountDeletionTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    UserRepository users;
    @Autowired
    IdVerificationRepository verifications;
    @Autowired
    FavoriteRepository favorites;

    @Test
    void customerDeletesAccount_bookingCancelled_tokenAndLoginStopWorking_emailIsFreeAgain() throws Exception {
        String owner = verifiedOwner("del-owner1@test.com");
        long shopId = call(post("/api/owner/shops"), owner, shopBody(), 201).get("id").asLong();
        long cutId = addService(owner, shopId);
        LocalDate day = openTomorrow(owner, shopId);

        JsonNode reg = call(post("/api/auth/register"), null, """
                {"email":"del-cust1@test.com","phone":"01055555555","password":"password123","fullName":"Sara Ali"}""", 201);
        String customer = reg.get("token").asText();
        long userId = reg.get("user").get("id").asLong();
        long bookingId = call(post("/api/bookings"), customer, """
                {"shopId":%d,"serviceIds":[%d],"startTime":"%sT10:00:00","notes":"Gate code 1234"}"""
                .formatted(shopId, cutId, day), 201).get("id").asLong();
        call(put("/api/favorites/" + shopId), customer, null, 204);

        // Wrong password: nothing happens
        call(post("/api/auth/delete-account"), customer, """
                {"password":"wrong-one"}""", 400);
        call(get("/api/auth/me"), customer, null, 200);

        call(post("/api/auth/delete-account"), customer, """
                {"password":"password123"}""", 204);

        // The old token and the old login are dead
        call(get("/api/auth/me"), customer, null, 401);
        call(post("/api/auth/login"), null, """
                {"identifier":"del-cust1@test.com","password":"password123"}""", 401);
        call(post("/api/auth/login"), null, """
                {"identifier":"01055555555","password":"password123"}""", 401);

        // The shop sees the booking cancelled, with no name, phone or notes left
        JsonNode shopBookings = call(get("/api/owner/shops/" + shopId + "/bookings?from=" + day), owner, null, 200);
        JsonNode b = null;
        for (JsonNode x : shopBookings) if (x.get("id").asLong() == bookingId) b = x;
        assertThat(b).isNotNull();
        assertThat(b.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(b.get("customerName").asText()).isEqualTo("Deleted user");
        assertThat(b.get("customerPhone").isNull()).isTrue();
        assertThat(b.path("notes").isMissingNode() || b.get("notes").isNull()).isTrue();

        var deleted = users.findById(userId).orElseThrow();
        assertThat(deleted.isDeleted()).isTrue();
        assertThat(deleted.getEmail()).doesNotContain("del-cust1");
        assertThat(favorites.countByUserId(userId)).isZero();

        // The same email and phone can sign up again
        call(post("/api/auth/register"), null, """
                {"email":"del-cust1@test.com","phone":"01055555555","password":"password123","fullName":"Sara"}""", 201);
    }

    @Test
    void shopOwnerDeletesAccount_idDocumentsGone_shopHidden_customersRefunded() throws Exception {
        String owner = register("del-owner2@test.com", "SHOP_OWNER");
        long ownerId = call(get("/api/auth/me"), owner, null, 200).get("id").asLong();
        approve(owner, "del-owner2@test.com");
        long shopId = call(post("/api/owner/shops"), owner, shopBody(), 201).get("id").asLong();
        long cutId = addService(owner, shopId);
        LocalDate day = openTomorrow(owner, shopId);
        assertThat(verifications.findByUserId(ownerId)).isNotEmpty();

        String customer = register("del-cust2@test.com", "CUSTOMER");
        long bookingId = call(post("/api/bookings"), customer, """
                {"shopId":%d,"serviceIds":[%d],"startTime":"%sT10:00:00"}""".formatted(shopId, cutId, day), 201)
                .get("id").asLong();
        call(patch("/api/owner/bookings/" + bookingId + "/status"), owner, """
                {"status":"CONFIRMED"}""", 200);
        call(post("/api/bookings/" + bookingId + "/deposit"), customer, """
                {"method":"WALLET"}""", 200);
        call(put("/api/favorites/" + shopId), customer, null, 204);

        call(post("/api/auth/delete-account"), owner, """
                {"password":"password123"}""", 204);

        assertThat(verifications.findByUserId(ownerId)).isEmpty();
        call(get("/api/shops/" + shopId), null, null, 404);
        assertThat(call(get("/api/favorites"), customer, null, 200)).isEmpty();
        assertThat(favorites.findAll()).noneMatch(f -> f.getShop().getId() == shopId);

        JsonNode mine = call(get("/api/bookings/mine"), customer, null, 200);
        assertThat(mine.get(0).get("status").asText()).isEqualTo("CANCELLED");
        assertThat(mine.get(0).get("depositStatus").asText()).isEqualTo("REFUNDED");
        JsonNode inbox = call(get("/api/notifications"), customer, null, 200);
        assertThat(inbox).anySatisfy(n -> assertThat(n.get("type").asText()).isEqualTo("BOOKING_CANCELLED_BY_SHOP"));
    }

    @Test
    void adminAccountCannotBeDeletedFromTheApp() throws Exception {
        call(post("/api/auth/delete-account"), adminToken(), """
                {"password":"password123"}""", 400);
        call(post("/api/auth/delete-account"), null, """
                {"password":"password123"}""", 401);
    }

    // ---------- helpers ----------

    private String verifiedOwner(String email) throws Exception {
        String owner = register(email, "SHOP_OWNER");
        approve(owner, email);
        return owner;
    }

    private void approve(String owner, String email) throws Exception {
        String admin = adminToken();
        for (JsonNode v : call(get("/api/admin/verifications"), admin, null, 200)) {
            if (v.get("email").asText().equals(email)) {
                call(post("/api/admin/verifications/" + v.get("id").asLong() + "/approve"), admin, null, 200);
            }
        }
    }

    private static MockMultipartFile idPhoto(String part) {
        return new MockMultipartFile(part, part + ".jpg", "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3});
    }

    private long addService(String owner, long shopId) throws Exception {
        return call(post("/api/owner/shops/" + shopId + "/services"), owner, """
                {"category":"HAIRCUT","name":"Cut","price":200,"durationMinutes":30}""", 201).get("id").asLong();
    }

    private LocalDate openTomorrow(String owner, long shopId) throws Exception {
        LocalDate tomorrow = LocalDate.now(ZoneOffset.UTC).plusDays(1);
        call(put("/api/owner/shops/" + shopId + "/working-hours"), owner, """
                {"days":[{"dayOfWeek":"%s","openTime":"10:00","closeTime":"12:00","closed":false}]}"""
                .formatted(tomorrow.getDayOfWeek()), 200);
        return tomorrow;
    }

    private String shopBody() {
        return """
                {"name":"Deletion Test Shop","shopType":"MEN","city":"Cairo",
                 "latitude":30.0444,"longitude":31.2357,"chairs":1}""";
    }

    private String adminToken() throws Exception {
        return call(post("/api/auth/login"), null, """
                {"identifier":"admin@wecare.app","password":"password123"}""", 200).get("token").asText();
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
