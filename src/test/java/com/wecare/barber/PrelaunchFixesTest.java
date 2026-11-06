package com.wecare.barber;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wecare.barber.service.BookingLifecycleJob;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Unconfirmed bookings expire, finished ones complete on their own, the fee shows before booking, admin Shops tab. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:prelaunch;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class PrelaunchFixesTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    BookingLifecycleJob lifecycle;

    private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");

    @Test
    void unconfirmedBooking_expiresAfter12Hours_customerIsTold_slotIsFreed() throws Exception {
        String owner = verifiedOwner("pl-owner1@test.com");
        String customer = register("pl-cust1@test.com");
        long shopId = shop(owner);
        long cutId = addService(owner, shopId, 200);
        LocalDate day = openIn(owner, shopId, 3);
        long id = call(post("/api/bookings"), customer, booking(shopId, cutId, day, "10:00"), 201).get("id").asLong();

        lifecycle.runOnce(Instant.now().plus(Duration.ofHours(11)));
        assertThat(bookingOf(customer, id).get("status").asText()).isEqualTo("PENDING");

        lifecycle.runOnce(Instant.now().plus(Duration.ofHours(12)).plusSeconds(60));
        JsonNode b = bookingOf(customer, id);
        assertThat(b.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(b.get("depositStatus").asText()).isEqualTo("VOID");
        assertThat(call(get("/api/notifications"), customer, null, 200).get(0).get("type").asText()).isEqualTo("BOOKING_EXPIRED");
        JsonNode slots = call(get("/api/shops/" + shopId + "/slots?date=" + day + "&serviceIds=" + cutId), null, null, 200);
        assertThat(slots.get("slots")).anySatisfy(s -> assertThat(s.get("start").asText()).isEqualTo(day + "T10:00:00"));
        // A barber can't confirm it any more
        call(patch("/api/owner/bookings/" + id + "/status"), owner, """
                {"status":"CONFIRMED"}""", 400);
    }

    @Test
    void unconfirmedBooking_expiresAtItsStartTime_ifThatComesFirst() throws Exception {
        String owner = verifiedOwner("pl-owner2@test.com");
        String customer = register("pl-cust2@test.com");
        long shopId = shop(owner);
        long cutId = addService(owner, shopId, 200);
        LocalDate day = openIn(owner, shopId, 1);
        long id = call(post("/api/bookings"), customer, booking(shopId, cutId, day, "11:00"), 201).get("id").asLong();
        Instant start = day.atTime(11, 0).atZone(CAIRO).toInstant();

        // Whichever comes first: 12 hours after booking, or the start time. Never later than the start.
        Instant twelveHours = Instant.now().plus(Duration.ofHours(12));
        Instant deadline = start.isBefore(twelveHours) ? start : twelveHours;
        lifecycle.runOnce(deadline.minusSeconds(120));
        assertThat(bookingOf(customer, id).get("status").asText()).isEqualTo("PENDING");
        lifecycle.runOnce(start.plusSeconds(1));
        assertThat(bookingOf(customer, id).get("status").asText()).isEqualTo("CANCELLED");
    }

    @Test
    void confirmedBooking_completesThreeHoursAfterItEnds_thenCustomerCanRate_andBarberCanStillMarkNoShow() throws Exception {
        String owner = verifiedOwner("pl-owner3@test.com");
        String customer = register("pl-cust3@test.com");
        long shopId = shop(owner);
        long cutId = addService(owner, shopId, 200);
        LocalDate day = openIn(owner, shopId, 2);
        long rated = call(post("/api/bookings"), customer, booking(shopId, cutId, day, "10:00"), 201).get("id").asLong();
        long noShow = call(post("/api/bookings"), customer, booking(shopId, cutId, day, "11:00"), 201).get("id").asLong();
        for (long id : new long[]{rated, noShow}) {
            call(patch("/api/owner/bookings/" + id + "/status"), owner, """
                    {"status":"CONFIRMED"}""", 200);
        }
        Instant end = day.atTime(11, 30).atZone(CAIRO).toInstant(); // the later one ends 11:30

        lifecycle.runOnce(end.plus(Duration.ofHours(2)));
        assertThat(bookingOf(customer, rated).get("status").asText()).isEqualTo("COMPLETED"); // ended 10:30, 3h passed
        assertThat(bookingOf(customer, noShow).get("status").asText()).isEqualTo("CONFIRMED");
        lifecycle.runOnce(end.plus(Duration.ofHours(3)).plusSeconds(60));
        assertThat(bookingOf(customer, noShow).get("status").asText()).isEqualTo("COMPLETED");
        assertThat(call(get("/api/notifications"), customer, null, 200).get(0).get("type").asText()).isEqualTo("REVIEW_REQUEST");

        call(post("/api/bookings/" + rated + "/review"), customer, """
                {"rating":5,"comment":"Great"}""", 201);
        // Rated: the barber can't turn it into a no-show; unrated: they can
        call(patch("/api/owner/bookings/" + rated + "/status"), owner, """
                {"status":"NO_SHOW"}""", 400);
        JsonNode fixed = call(patch("/api/owner/bookings/" + noShow + "/status"), owner, """
                {"status":"NO_SHOW"}""", 200);
        assertThat(fixed.get("status").asText()).isEqualTo("NO_SHOW");
        // Other moves from COMPLETED are still refused
        call(patch("/api/owner/bookings/" + rated + "/status"), owner, """
                {"status":"CANCELLED"}""", 400);
    }

    @Test
    void slots_showTheBookingFee_beforeBooking() throws Exception {
        String owner = verifiedOwner("pl-owner4@test.com");
        long shopId = shop(owner);
        long cutId = addService(owner, shopId, 300);
        LocalDate day = openIn(owner, shopId, 1);
        JsonNode slots = call(get("/api/shops/" + shopId + "/slots?date=" + day + "&serviceIds=" + cutId), null, null, 200);
        assertThat(slots.get("totalPrice").decimalValue()).isEqualByComparingTo("300");
        assertThat(slots.get("bookingFee").decimalValue()).isEqualByComparingTo("34");
    }

    @Test
    void adminShopsTab_hideUnhideAndFeatured() throws Exception {
        String owner = verifiedOwner("pl-owner5@test.com");
        String customer = register("pl-cust5@test.com");
        long shopId = shop(owner);
        addService(owner, shopId, 200);
        String admin = login("admin@wecare.app");
        String mod = moderator("pl-mod5@test.com", admin);

        JsonNode list = call(get("/api/admin/shops?q=pl-owner5"), admin, null, 200);
        assertThat(list).hasSize(1);
        assertThat(list.get(0).get("listed").asBoolean()).isTrue();
        assertThat(list.get(0).get("ownerEmail").asText()).isEqualTo("pl-owner5@test.com");
        call(get("/api/admin/shops"), customer, null, 403);
        call(get("/api/admin/shops"), owner, null, 403);

        call(patch("/api/admin/shops/" + shopId + "/featured?value=true"), admin, null, 200);
        call(patch("/api/admin/shops/" + shopId + "/featured?value=false"), mod, null, 403);

        // Moderator hides it: gone for customers (shop page, search, featured), owner not banned
        call(post("/api/admin/shops/" + shopId + "/hide"), mod, """
                {"reason":""}""", 400);
        JsonNode hidden = call(post("/api/admin/shops/" + shopId + "/hide"), mod, """
                {"reason":"Fake photos"}""", 200);
        assertThat(hidden.get("listed").asBoolean()).isFalse();
        assertThat(hidden.get("featured").asBoolean()).isFalse();
        assertThat(hidden.get("hiddenReason").asText()).isEqualTo("Fake photos");
        assertThat(hidden.get("ownerBanned").asBoolean()).isFalse();
        call(get("/api/shops/" + shopId), null, null, 404);
        assertThat(call(get("/api/shops/search?lat=30.0444&lng=31.2357&radiusKm=5"), null, null, 200))
                .noneSatisfy(s -> assertThat(s.get("id").asLong()).isEqualTo(shopId));
        assertThat(call(get("/api/shops/featured"), null, null, 200))
                .noneSatisfy(s -> assertThat(s.get("id").asLong()).isEqualTo(shopId));
        assertThat(call(get("/api/admin/shops?filter=HIDDEN"), admin, null, 200))
                .anySatisfy(s -> assertThat(s.get("id").asLong()).isEqualTo(shopId));
        call(patch("/api/admin/shops/" + shopId + "/featured?value=true"), admin, null, 400);

        call(post("/api/admin/shops/" + shopId + "/unhide"), customer, null, 403);
        assertThat(call(post("/api/admin/shops/" + shopId + "/unhide"), mod, null, 200).get("listed").asBoolean()).isTrue();
        call(get("/api/shops/" + shopId), null, null, 200);
    }

    private JsonNode bookingOf(String customer, long id) throws Exception {
        for (JsonNode b : call(get("/api/bookings/mine"), customer, null, 200)) {
            if (b.get("id").asLong() == id) return b;
        }
        throw new AssertionError("booking " + id + " not found");
    }

    private String login(String email) throws Exception {
        return call(post("/api/auth/login"), null, """
                {"identifier":"%s","password":"password123"}""".formatted(email), 200).get("token").asText();
    }

    private String moderator(String email, String admin) throws Exception {
        register(email);
        long id = call(get("/api/admin/users?q=" + email), admin, null, 200).get(0).get("id").asLong();
        call(patch("/api/admin/users/" + id + "/role?role=MODERATOR"), admin, null, 200);
        return login(email);
    }

    /** Opens the shop 10:00-12:00 on the day {@code days} from today (Cairo time). */
    private LocalDate openIn(String owner, long shopId, int days) throws Exception {
        LocalDate day = LocalDate.now(CAIRO).plusDays(days);
        call(put("/api/owner/shops/" + shopId + "/working-hours"), owner, """
                {"days":[{"dayOfWeek":"%s","openTime":"10:00","closeTime":"12:00","closed":false}]}"""
                .formatted(day.getDayOfWeek()), 200);
        return day;
    }


    private long shop(String owner) throws Exception {
        return call(post("/api/owner/shops"), owner, """
                {"name":"Prelaunch Barber","shopType":"MEN","city":"Cairo",
                 "latitude":30.0444,"longitude":31.2357,"chairs":1}""", 201).get("id").asLong();
    }

    private long addService(String owner, long shopId, int price) throws Exception {
        return call(post("/api/owner/shops/" + shopId + "/services"), owner, """
                {"category":"HAIRCUT","name":"Cut","price":%d,"durationMinutes":30}""".formatted(price), 201)
                .get("id").asLong();
    }

    private static String booking(long shopId, long serviceId, LocalDate day, String time) {
        return """
                {"shopId":%d,"serviceIds":[%d],"startTime":"%sT%s"}""".formatted(shopId, serviceId, day, time);
    }

    /** Barber sign-up (account, location and ID in one form), then an admin approves the ID. */
    private String verifiedOwner(String email) throws Exception {
        String res = mvc.perform(multipart("/api/auth/register/owner").file(idPhoto("front")).file(idPhoto("back"))
                        .param("email", email).param("password", "password123").param("fullName", "Owner")
                        .param("city", "Cairo").param("area", "Zamalek").param("address", "12 Brazil St")
                        .param("latitude", "30.0626").param("longitude", "31.2197")
                        .param("idNumber", "2900 1011 234567"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String owner = json.readTree(res).get("token").asText();
        String admin = call(post("/api/auth/login"), null, """
                {"identifier":"admin@wecare.app","password":"password123"}""", 200).get("token").asText();
        for (JsonNode v : call(get("/api/admin/verifications"), admin, null, 200)) {
            if (v.get("email").asText().equals(email)) {
                call(post("/api/admin/verifications/" + v.get("id").asLong() + "/approve"), admin, null, 200);
            }
        }
        return owner;
    }

    private static MockMultipartFile idPhoto(String part) {
        return new MockMultipartFile(part, part + ".jpg", "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3});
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
