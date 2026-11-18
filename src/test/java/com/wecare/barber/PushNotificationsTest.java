package com.wecare.barber;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wecare.barber.domain.DeviceToken;
import com.wecare.barber.push.PushSender;
import com.wecare.barber.repo.DeviceTokenRepository;
import com.wecare.barber.push.NudgeMessages;
import com.wecare.barber.service.BookingNudgeJob;
import com.wecare.barber.service.BookingReminderJob;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Device registration, pushes sent after commit (with a fake sender), and the 2-hour booking reminder. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class PushNotificationsTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired DeviceTokenRepository devices;
    @Autowired BookingReminderJob reminders;
    @Autowired BookingNudgeJob nudges;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @MockitoBean PushSender sender;

    @BeforeEach
    void pushOn() {
        when(sender.enabled()).thenReturn(true);
        when(sender.send(any())).thenReturn(PushSender.Result.SENT);
    }

    @Test
    void registerUnregister_tokenMovesToTheLastUser_andOnlyTheOwnerCanRemoveIt() throws Exception {
        String alice = register("push-alice@test.com");
        String bob = register("push-bob@test.com");
        long aliceId = me(alice);
        long bobId = me(bob);

        call(post("/api/push/devices"), null, """
                {"token":"tok-1","platform":"android"}""", 401);
        call(post("/api/push/devices"), alice, """
                {"token":"tok-1","platform":"symbian"}""", 400);
        call(post("/api/push/devices"), alice, """
                {"token":"  ","platform":"ios"}""", 400);
        call(post("/api/push/devices"), alice, """
                {"token":"%s","platform":"ios"}""".formatted("x".repeat(DeviceToken.MAX_TOKEN_LENGTH + 1)), 400);

        call(post("/api/push/devices"), alice, """
                {"token":"tok-1","platform":"android","language":"ar"}""", 204);
        call(post("/api/push/devices"), alice, """
                {"token":"tok-1","platform":"android","language":"ar"}""", 204); // again: still one row
        assertThat(devices.findByUserId(aliceId)).extracting(DeviceToken::getToken).containsExactly("tok-1");

        // Bob logs in on the same phone: the token is his now
        call(post("/api/push/devices"), bob, """
                {"token":"tok-1","platform":"android"}""", 204);
        assertThat(devices.findByUserId(aliceId)).isEmpty();
        assertThat(devices.findByUserId(bobId)).extracting(DeviceToken::getToken).containsExactly("tok-1");

        // Alice can't remove Bob's token; Bob can
        call(delete("/api/push/devices"), alice, """
                {"token":"tok-1"}""", 204);
        assertThat(devices.findByToken("tok-1")).isPresent();
        call(delete("/api/push/devices"), bob, """
                {"token":"tok-1"}""", 204);
        assertThat(devices.findByToken("tok-1")).isEmpty();
    }

    @Test
    void notificationIsPushedToTheRecipientsDevices_deadTokensAreDropped() throws Exception {
        Fixture f = confirmedBookingTomorrow("push-owner1@test.com", "push-cust1@test.com", false);
        call(post("/api/push/devices"), f.customer, """
                {"token":"cust-phone","platform":"ios","language":"en"}""", 204);
        call(post("/api/push/devices"), f.customer, """
                {"token":"cust-old-phone","platform":"android"}""", 204);
        when(sender.send(argThat(m -> m != null && m.token().equals("cust-old-phone")))).thenReturn(PushSender.Result.UNREGISTERED);

        // The shop cancels: the customer gets BOOKING_CANCELLED_BY_SHOP
        call(patch("/api/owner/bookings/" + f.bookingId + "/status"), f.owner, """
                {"status":"CANCELLED"}""", 200);

        ArgumentCaptor<PushSender.PushMessage> sent = ArgumentCaptor.forClass(PushSender.PushMessage.class);
        verify(sender, timeout(5000).atLeast(2)).send(sent.capture());
        PushSender.PushMessage toPhone = sent.getAllValues().stream()
                .filter(m -> m.token().equals("cust-phone") && "BOOKING_CANCELLED_BY_SHOP".equals(m.data().get("type")))
                .findFirst().orElseThrow();
        assertThat(toPhone.data()).containsEntry("bookingId", String.valueOf(f.bookingId));
        assertThat(toPhone.title()).isEqualTo("Booking cancelled");
        assertThat(toPhone.body()).contains("Push Test Shop");

        // FCM said the old phone's token is dead: it's gone
        long customerId = me(f.customer);
        waitUntil(() -> devices.findByUserId(customerId).size() == 1);
        assertThat(devices.findByUserId(customerId)).extracting(DeviceToken::getToken).containsExactly("cust-phone");
    }

    @Test
    void reminderGoesOutOnceAboutTwoHoursBefore() throws Exception {
        Fixture f = confirmedBookingTomorrow("push-owner2@test.com", "push-cust2@test.com", true);
        call(post("/api/push/devices"), f.customer, """
                {"token":"remind-phone","platform":"android","language":"ar"}""", 204);
        Instant start = f.start.atZone(ZoneId.of("Africa/Cairo")).toInstant();

        assertThat(reminders.sendDueReminders(start.minus(Duration.ofHours(3)))).isZero(); // too early
        assertThat(reminders.sendDueReminders(start.minus(Duration.ofMinutes(115)))).isEqualTo(1);
        assertThat(reminders.sendDueReminders(start.minus(Duration.ofMinutes(105)))).isZero(); // already sent
        assertThat(reminders.sendDueReminders(start.minus(Duration.ofMinutes(5)))).isZero();

        JsonNode inbox = call(get("/api/notifications"), f.customer, null, 200);
        List<JsonNode> reminderNotes = new java.util.ArrayList<>();
        inbox.forEach(n -> { if (n.get("type").asText().equals("BOOKING_REMINDER")) reminderNotes.add(n); });
        assertThat(reminderNotes).hasSize(1);
        assertThat(reminderNotes.get(0).get("bookingId").asLong()).isEqualTo(f.bookingId);

        verify(sender, timeout(5000).times(1)).send(argThat(m -> m != null && m.token().equals("remind-phone")
                && "BOOKING_REMINDER".equals(m.data().get("type"))
                && m.body().contains("Push Test Shop") && m.title().equals("تذكير بموعدك")));
    }

    @Test
    void monthlyNudge_onlyAfterAMonthWithoutBookings_onceAMonth_withANewMessageEachTime() throws Exception {
        Fixture f = confirmedBookingTomorrow("push-owner3@test.com", "push-cust3@test.com", false); // booked, in 2 days
        String newbie = register("push-newbie@test.com"); // never booked
        call(post("/api/push/devices"), f.customer, """
                {"token":"nudge-phone","platform":"android","language":"ar"}""", 204);
        call(post("/api/push/devices"), newbie, """
                {"token":"newbie-phone","platform":"ios","language":"en"}""", 204);
        Instant now = Instant.now();

        // 10 days on: the booking is recent and the newbie's account is too young
        nudges.sendDueNudges(now.plus(Duration.ofDays(10)));
        assertThat(nudgesIn(f.customer)).isEmpty();
        assertThat(nudgesIn(newbie)).isEmpty();

        // 40 days on: both are due. The customer who booked gets a "returning" message (it may name their shop)
        Instant firstRun = now.plus(Duration.ofDays(40));
        nudges.sendDueNudges(firstRun);
        List<JsonNode> custNudges = nudgesIn(f.customer);
        List<JsonNode> newbieNudges = nudgesIn(newbie);
        assertThat(custNudges).hasSize(1);
        assertThat(newbieNudges).hasSize(1);
        String firstKey = custNudges.get(0).get("note").asText();
        assertThat(firstKey).startsWith("R");
        assertThat(custNudges.get(0).get("shopName").asText()).isEqualTo("Push Test Shop");
        assertThat(newbieNudges.get(0).get("note").asText()).startsWith("F");

        NudgeMessages.Message m = NudgeMessages.byKey(firstKey);
        verify(sender, timeout(5000)).send(argThat(p -> p != null && p.token().equals("nudge-phone")
                && "BOOKING_NUDGE".equals(p.data().get("type"))
                && p.title().equals(m.titleAr().replace("{shop}", "Push Test Shop"))
                && p.body().equals(m.bodyAr().replace("{shop}", "Push Test Shop"))));
        NudgeMessages.Message n = NudgeMessages.byKey(newbieNudges.get(0).get("note").asText());
        verify(sender, timeout(5000)).send(argThat(p -> p != null && p.token().equals("newbie-phone")
                && p.title().equals(n.titleEn()) && p.body().equals(n.bodyEn())));

        // The next day (and until a month has passed): nothing new
        nudges.sendDueNudges(firstRun.plus(Duration.ofDays(1)));
        nudges.sendDueNudges(firstRun.plus(Duration.ofDays(29)));
        assertThat(nudgesIn(f.customer)).hasSize(1);
        assertThat(nudgesIn(newbie)).hasSize(1);

        // A month later: the next nudge, with a different message
        nudges.sendDueNudges(firstRun.plus(Duration.ofDays(30)));
        custNudges = nudgesIn(f.customer);
        assertThat(custNudges).hasSize(2);
        assertThat(custNudges.get(0).get("note").asText()).isNotEqualTo(firstKey); // newest first
        assertThat(nudgesIn(newbie)).hasSize(2);
    }

    @Test
    void monthlyNudge_skipsCustomersWithABookingComingUp_andShopOwners() throws Exception {
        Fixture f = confirmedBookingTomorrow("push-owner4@test.com", "push-cust4@test.com", true); // in 2 days
        // An old account, so only the upcoming booking can keep the nudge away
        jdbc.update("update users set created_at = ? where email = ?",
                java.sql.Timestamp.from(Instant.now().minus(Duration.ofDays(100))), "push-cust4@test.com");
        nudges.sendDueNudges(Instant.now());
        assertThat(nudgesIn(f.customer)).isEmpty();
        // Long after the visit the customer is due; the shop owner never is
        nudges.sendDueNudges(Instant.now().plus(Duration.ofDays(400)));
        assertThat(nudgesIn(f.customer)).hasSize(1);
        assertThat(nudgesIn(f.owner)).isEmpty();
    }

    private List<JsonNode> nudgesIn(String token) throws Exception {
        List<JsonNode> found = new java.util.ArrayList<>();
        call(get("/api/notifications"), token, null, 200).forEach(x -> {
            if (x.get("type").asText().equals("BOOKING_NUDGE")) found.add(x);
        });
        return found;
    }

    @Test
    void accountDeletionRemovesTheDevices() throws Exception {
        String carol = register("push-carol@test.com");
        long carolId = me(carol);
        call(post("/api/push/devices"), carol, """
                {"token":"carol-phone","platform":"ios"}""", 204);
        call(post("/api/auth/delete-account"), carol, """
                {"password":"password123"}""", 204);
        assertThat(devices.findByUserId(carolId)).isEmpty();
    }

    @Test
    void banRemovesTheDevices() throws Exception {
        String dave = register("push-dave@test.com");
        long daveId = me(dave);
        call(post("/api/push/devices"), dave, """
                {"token":"dave-phone","platform":"android"}""", 204);
        String admin = call(post("/api/auth/login"), null, """
                {"identifier":"admin@wecare.app","password":"password123"}""", 200).get("token").asText();
        call(post("/api/admin/users/" + daveId + "/ban"), admin, """
                {"reason":"spam"}""", 200);
        assertThat(devices.findByUserId(daveId)).isEmpty();
    }

    // ---------- helpers ----------

    record Fixture(String owner, String customer, long bookingId, LocalDateTime start) {
    }

    private Fixture confirmedBookingTomorrow(String ownerEmail, String customerEmail, boolean confirm) throws Exception {
        String owner = registerOwner(ownerEmail);
        approve(ownerEmail);
        long shopId = call(post("/api/owner/shops"), owner, """
                {"name":"Push Test Shop","shopType":"MEN","city":"Cairo","timeZone":"Africa/Cairo",
                 "latitude":30.0444,"longitude":31.2357,"chairs":1}""", 201).get("id").asLong();
        long cutId = call(post("/api/owner/shops/" + shopId + "/services"), owner, """
                {"category":"HAIRCUT","name":"Cut","price":200,"durationMinutes":30}""", 201).get("id").asLong();
        LocalDate day = LocalDate.now(ZoneOffset.UTC).plusDays(2);
        call(put("/api/owner/shops/" + shopId + "/working-hours"), owner, """
                {"days":[{"dayOfWeek":"%s","openTime":"10:00","closeTime":"12:00","closed":false}]}"""
                .formatted(day.getDayOfWeek()), 200);
        String customer = register(customerEmail);
        LocalDateTime start = day.atTime(10, 0);
        long bookingId = call(post("/api/bookings"), customer, """
                {"shopId":%d,"serviceIds":[%d],"startTime":"%s"}""".formatted(shopId, cutId, start), 201)
                .get("id").asLong();
        if (confirm) {
            call(patch("/api/owner/bookings/" + bookingId + "/status"), owner, """
                    {"status":"CONFIRMED"}""", 200);
        }
        return new Fixture(owner, customer, bookingId, start);
    }

    private static void waitUntil(java.util.function.BooleanSupplier ok) throws InterruptedException {
        for (int i = 0; i < 100 && !ok.getAsBoolean(); i++) Thread.sleep(50);
    }

    private long me(String token) throws Exception {
        return call(get("/api/auth/me"), token, null, 200).get("id").asLong();
    }

    private void approve(String email) throws Exception {
        String admin = call(post("/api/auth/login"), null, """
                {"identifier":"admin@wecare.app","password":"password123"}""", 200).get("token").asText();
        for (JsonNode v : call(get("/api/admin/verifications"), admin, null, 200)) {
            if (v.get("email").asText().equals(email)) {
                call(post("/api/admin/verifications/" + v.get("id").asLong() + "/approve"), admin, null, 200);
            }
        }
    }

    private static MockMultipartFile idPhoto(String part) {
        return new MockMultipartFile(part, part + ".jpg", "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3});
    }

    private String registerOwner(String email) throws Exception {
        String res = mvc.perform(multipart("/api/auth/register/owner").file(idPhoto("front")).file(idPhoto("back"))
                        .param("email", email).param("password", "password123").param("fullName", "Test")
                        .param("city", "Cairo").param("area", "Zamalek").param("address", "12 Brazil St")
                        .param("latitude", "30.0626").param("longitude", "31.2197")
                        .param("idNumber", "2900 1011 234567"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(res).get("token").asText();
    }

    private String register(String email) throws Exception {
        return call(post("/api/auth/register"), null, """
                {"email":"%s","password":"password123","fullName":"Test"}""".formatted(email), 201)
                .get("token").asText();
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, String body, int expected) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        String res = mvc.perform(req).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return res.isEmpty() ? null : json.readTree(res);
    }
}
