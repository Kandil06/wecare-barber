package com.wecare.barber;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Customer moves an existing booking to another free time instead of cancel + rebook. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:reschedule;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class RescheduleBookingTest {

    /** A clock the test can move forward; real time unless {@link #fixed} is set. */
    static class TestClock extends Clock {
        volatile Instant fixed;

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) {
            TestClock outer = this;
            return new Clock() {
                @Override public ZoneId getZone() { return zone; }
                @Override public Clock withZone(ZoneId z) { return outer.withZone(z); }
                @Override public Instant instant() { return outer.instant(); }
            };
        }
        @Override public Instant instant() { return fixed != null ? fixed : Instant.now(); }
    }

    @TestConfiguration
    static class ClockConfig {
        @Bean
        @Primary
        TestClock testClock() {
            return new TestClock();
        }
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    TestClock clock;

    @AfterEach
    void resetClock() {
        clock.fixed = null;
    }

    @Test
    void customerMovesBooking_samePriceAndStatus_ownerIsNotified_oldSlotFreed() throws Exception {
        String owner = verifiedOwner("rs-owner1@test.com");
        String customer = register("rs-cust1@test.com");
        long shopId = shop(owner);
        long cutId = addService(owner, shopId, 300);
        LocalDate tomorrow = openTomorrow(owner, shopId);

        JsonNode created = call(post("/api/bookings"), customer, booking(shopId, cutId, tomorrow, "10:00"), 201);
        long id = created.get("id").asLong();
        assertThat(created.get("canReschedule").asBoolean()).isTrue();
        call(patch("/api/owner/bookings/" + id + "/status"), owner, """
                {"status":"CONFIRMED"}""", 200);

        // Its own slot doesn't block it: moving 30 minutes later overlaps nothing else (1 chair)
        JsonNode moved = call(post("/api/bookings/" + id + "/reschedule"), customer, start(tomorrow, "10:30"), 200);
        assertThat(moved.get("startTime").asText()).isEqualTo(tomorrow + "T10:30:00");
        assertThat(moved.get("endTime").asText()).isEqualTo(tomorrow + "T11:00:00");
        assertThat(moved.get("totalPrice").decimalValue()).isEqualByComparingTo("300");
        assertThat(moved.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(moved.get("depositStatus").asText()).isEqualTo("NOT_DUE");
        assertThat(moved.get("depositAmount").decimalValue()).isZero();
        assertThat(moved.get("freeCancellationUntil").asText()).isEqualTo(tomorrow + "T07:30:00");

        // Overlapping its own current slot is fine too
        call(post("/api/bookings/" + id + "/reschedule"), customer, start(tomorrow, "10:15"), 200);

        JsonNode inbox = call(get("/api/notifications"), owner, null, 200);
        assertThat(inbox.get(0).get("type").asText()).isEqualTo("BOOKING_RESCHEDULED");
        assertThat(inbox.get(0).get("bookingId").asLong()).isEqualTo(id);
        assertThat(inbox.get(0).get("bookingStart").asText()).isEqualTo(tomorrow + "T10:15:00");

        // The barber's list shows the new time, and the old 10:00 is bookable again... except it overlaps 10:15
        JsonNode list = call(get("/api/owner/shops/" + shopId + "/bookings?from=" + tomorrow + "&to=" + tomorrow), owner, null, 200);
        assertThat(list).hasSize(1);
        assertThat(list.get(0).get("startTime").asText()).isEqualTo(tomorrow + "T10:15:00");
        JsonNode slots = call(get("/api/shops/" + shopId + "/slots?date=" + tomorrow + "&serviceIds=" + cutId), null, null, 200);
        assertThat(slots.get("slots")).noneSatisfy(s -> assertThat(s.get("start").asText()).isEqualTo(tomorrow + "T10:15:00"));
        assertThat(slots.get("slots")).anySatisfy(s -> assertThat(s.get("start").asText()).isEqualTo(tomorrow + "T11:00:00"));
    }

    @Test
    void slotTakenBySomeoneElse_isConflict() throws Exception {
        String owner = verifiedOwner("rs-owner2@test.com");
        String customer = register("rs-cust2@test.com");
        String other = register("rs-cust3@test.com");
        long shopId = shop(owner);
        long cutId = addService(owner, shopId, 200);
        LocalDate tomorrow = openTomorrow(owner, shopId);

        long mine = call(post("/api/bookings"), customer, booking(shopId, cutId, tomorrow, "10:00"), 201).get("id").asLong();
        call(post("/api/bookings"), other, booking(shopId, cutId, tomorrow, "11:00"), 201);

        call(post("/api/bookings/" + mine + "/reschedule"), customer, start(tomorrow, "11:00"), 409);
        call(post("/api/bookings/" + mine + "/reschedule"), customer, start(tomorrow, "10:45"), 409);
        // Outside opening hours is not a free slot either
        call(post("/api/bookings/" + mine + "/reschedule"), customer, start(tomorrow, "13:00"), 409);
        assertThat(call(get("/api/bookings/mine"), customer, null, 200).get(0).get("startTime").asText())
                .isEqualTo(tomorrow + "T10:00:00");
    }

    @Test
    void insideTheLateCancelWindow_cannotReschedule() throws Exception {
        String owner = verifiedOwner("rs-owner3@test.com");
        String customer = register("rs-cust4@test.com");
        long shopId = shop(owner);
        long cutId = addService(owner, shopId, 200);
        LocalDate tomorrow = openTomorrow(owner, shopId);
        long id = call(post("/api/bookings"), customer, booking(shopId, cutId, tomorrow, "10:00"), 201).get("id").asLong();

        // 08:00 in the shop (Cairo) is 2 hours before the 10:00 start: inside the 3-hour no-refund window
        clock.fixed = tomorrow.atTime(8, 0).atZone(ZoneId.of("Africa/Cairo")).toInstant();
        assertThat(call(get("/api/bookings/mine"), customer, null, 200).get(0).get("canReschedule").asBoolean()).isFalse();
        call(post("/api/bookings/" + id + "/reschedule"), customer, start(tomorrow, "11:00"), 400);

        // Cancelled bookings can't be moved either
        clock.fixed = null;
        call(post("/api/bookings/" + id + "/cancel"), customer, null, 200);
        call(post("/api/bookings/" + id + "/reschedule"), customer, start(tomorrow, "11:00"), 400);
    }

    @Test
    void thirdReschedule_isRefused() throws Exception {
        String owner = verifiedOwner("rs-owner4@test.com");
        String customer = register("rs-cust5@test.com");
        long shopId = shop(owner);
        long cutId = addService(owner, shopId, 200);
        LocalDate tomorrow = openTomorrow(owner, shopId);
        long id = call(post("/api/bookings"), customer, booking(shopId, cutId, tomorrow, "10:00"), 201).get("id").asLong();

        assertThat(call(post("/api/bookings/" + id + "/reschedule"), customer, start(tomorrow, "10:30"), 200)
                .get("canReschedule").asBoolean()).isTrue();
        assertThat(call(post("/api/bookings/" + id + "/reschedule"), customer, start(tomorrow, "11:00"), 200)
                .get("canReschedule").asBoolean()).isFalse();
        call(post("/api/bookings/" + id + "/reschedule"), customer, start(tomorrow, "11:30"), 400);
    }

    @Test
    void anotherCustomersBooking_isNotFound() throws Exception {
        String owner = verifiedOwner("rs-owner5@test.com");
        String customer = register("rs-cust6@test.com");
        String other = register("rs-cust7@test.com");
        long shopId = shop(owner);
        long cutId = addService(owner, shopId, 200);
        LocalDate tomorrow = openTomorrow(owner, shopId);
        long id = call(post("/api/bookings"), customer, booking(shopId, cutId, tomorrow, "10:00"), 201).get("id").asLong();

        call(post("/api/bookings/" + id + "/reschedule"), other, start(tomorrow, "11:00"), 404);
        call(post("/api/bookings/" + id + "/reschedule"), owner, start(tomorrow, "11:00"), 404);
        call(post("/api/bookings/" + id + "/reschedule"), null, start(tomorrow, "11:00"), 401);
        // Past times are rejected
        call(post("/api/bookings/" + id + "/reschedule"), customer, start(LocalDate.now(ZoneOffset.UTC).minusDays(1), "11:00"), 400);
    }

    // ---------- helpers (same style as BookingFlowTest) ----------

    private long shop(String owner) throws Exception {
        return call(post("/api/owner/shops"), owner, """
                {"name":"Reschedule Barber","shopType":"MEN","phone":"01012345678","city":"Cairo",
                 "latitude":30.0444,"longitude":31.2357,"chairs":1}""", 201).get("id").asLong();
    }

    private long addService(String owner, long shopId, int price) throws Exception {
        return call(post("/api/owner/shops/" + shopId + "/services"), owner, """
                {"category":"HAIRCUT","name":"Cut","price":%d,"durationMinutes":30}""".formatted(price), 201)
                .get("id").asLong();
    }

    private LocalDate openTomorrow(String owner, long shopId) throws Exception {
        LocalDate tomorrow = LocalDate.now(ZoneOffset.UTC).plusDays(1);
        call(put("/api/owner/shops/" + shopId + "/working-hours"), owner, """
                {"days":[{"dayOfWeek":"%s","openTime":"10:00","closeTime":"12:00","closed":false}]}"""
                .formatted(tomorrow.getDayOfWeek()), 200);
        return tomorrow;
    }

    private static String booking(long shopId, long serviceId, LocalDate day, String time) {
        return """
                {"shopId":%d,"serviceIds":[%d],"startTime":"%sT%s"}""".formatted(shopId, serviceId, day, time);
    }

    private static String start(LocalDate day, String time) {
        return """
                {"startTime":"%sT%s"}""".formatted(day, time);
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
