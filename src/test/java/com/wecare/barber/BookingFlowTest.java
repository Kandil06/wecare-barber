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

import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class BookingFlowTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;

    @Test
    void loginWorksWithEmailUsernameOrPhone_inLocalOrInternationalFormat() throws Exception {
        JsonNode registered = call(post("/api/auth/register"), null, """
                {"email":"cust5@test.com","username":"mohamedgroom","phone":"010 1234 5678","password":"password123","fullName":"Ali","role":"CUSTOMER"}
                """, 201);
        assertThat(registered.get("user").get("username").asText()).isEqualTo("mohamedgroom");
        assertThat(registered.get("user").get("phone").asText()).isEqualTo("+201012345678");

        for (String id : new String[]{"cust5@test.com", "MohamedGroom", "01012345678", "+20 101 234 5678", "00201012345678"}) {
            JsonNode auth = call(post("/api/auth/login"), null, """
                    {"identifier":"%s","password":"password123"}""".formatted(id), 200);
            assertThat(auth.get("user").get("username").asText()).as(id).isEqualTo("mohamedgroom");
        }
        call(post("/api/auth/login"), null, """
                {"identifier":"01012345678","password":"wrong-password"}""", 401);

        // Same phone in another format is a duplicate; a username that looks like a phone is rejected
        call(post("/api/auth/register"), null, """
                {"email":"cust6@test.com","phone":"+201012345678","password":"password123","fullName":"X"}""", 409);
        call(post("/api/auth/register"), null, """
                {"email":"cust7@test.com","username":"01099999999","password":"password123","fullName":"X"}""", 400);
    }

    @Test
    void barberConfirms_customerIsToldAndNothingIsCharged() throws Exception {
        String owner = verifiedOwner("owner2@test.com");
        String customer = register("cust4@test.com", "CUSTOMER");
        long shopId = call(post("/api/owner/shops"), owner, shopBody(), 201).get("id").asLong();
        long cutId = addService(owner, shopId, "HAIRCUT", 500);
        LocalDate tomorrow = openTomorrow(owner, shopId);

        JsonNode created = call(post("/api/bookings"), customer, bookingBody(shopId, cutId, tomorrow), 201);
        long bookingId = created.get("id").asLong();
        assertThat(created.get("status").asText()).isEqualTo("PENDING");
        assertThat(created.get("depositAmount").decimalValue()).isZero();
        assertThat(created.get("freeCancellationUntil").asText()).isEqualTo(tomorrow + "T07:00:00");
        assertThat(call(get("/api/notifications/unread-count"), customer, null, 200).get("count").asLong()).isZero();

        JsonNode confirmed = call(patch("/api/owner/bookings/" + bookingId + "/status"), owner, """
                {"status":"CONFIRMED"}""", 200);
        assertThat(confirmed.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(confirmed.get("depositStatus").asText()).isEqualTo("NOT_DUE");

        JsonNode inbox = call(get("/api/notifications"), customer, null, 200);
        assertThat(inbox).hasSize(1);
        assertThat(inbox.get(0).get("type").asText()).isEqualTo("BOOKING_CONFIRMED");
        assertThat(inbox.get(0).get("bookingId").asLong()).isEqualTo(bookingId);

        // Someone else can't read it
        String stranger = register("cust8@test.com", "CUSTOMER");
        call(post("/api/notifications/" + inbox.get(0).get("id").asLong() + "/read"), stranger, null, 404);

        call(post("/api/notifications/read-all"), customer, null, 204);
        assertThat(call(get("/api/notifications/unread-count"), customer, null, 200).get("count").asLong()).isZero();

        JsonNode cancelled = call(post("/api/bookings/" + bookingId + "/cancel"), customer, null, 200);
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(cancelled.get("cancellationFee").decimalValue()).isZero();
    }

    @Test
    void shopCancelsOrNoShow_nothingIsChargedAndItCantBeReopened() throws Exception {
        String owner = verifiedOwner("owner3@test.com");
        String customer = register("cust9@test.com", "CUSTOMER");
        long shopId = call(post("/api/owner/shops"), owner, shopBody(), 201).get("id").asLong();
        long cutId = addService(owner, shopId, "HAIRCUT", 200);
        LocalDate tomorrow = openTomorrow(owner, shopId);

        long first = confirmed(owner, customer, bookingBody(shopId, cutId, tomorrow));
        call(patch("/api/owner/bookings/" + first + "/status"), owner, """
                {"status":"CANCELLED"}""", 200);
        assertThat(call(get("/api/notifications"), customer, null, 200).get(0).get("type").asText())
                .isEqualTo("BOOKING_CANCELLED_BY_SHOP");

        long second = confirmed(owner, customer, bookingBody(shopId, cutId, tomorrow));
        JsonNode noShow = call(patch("/api/owner/bookings/" + second + "/status"), owner, """
                {"status":"NO_SHOW"}""", 200);
        assertThat(noShow.get("cancellationFee").decimalValue()).isZero();

        // Finished bookings can't be reopened
        call(patch("/api/owner/bookings/" + second + "/status"), owner, """
                {"status":"CONFIRMED"}""", 400);
    }

    @Test
    void onlyCompletedBookingsCanBeRated_oncePerBooking() throws Exception {
        String owner = verifiedOwner("owner4@test.com");
        String customer = register("cust10@test.com", "CUSTOMER");
        long shopId = call(post("/api/owner/shops"), owner, shopBody(), 201).get("id").asLong();
        long cutId = addService(owner, shopId, "HAIRCUT", 200);
        LocalDate tomorrow = openTomorrow(owner, shopId);
        long bookingId = call(post("/api/bookings"), customer, bookingBody(shopId, cutId, tomorrow), 201)
                .get("id").asLong();

        String review = """
                {"rating":4,"comment":"Great fade"}""";
        call(post("/api/bookings/" + bookingId + "/review"), customer, review, 400);

        call(patch("/api/owner/bookings/" + bookingId + "/status"), owner, """
                {"status":"COMPLETED"}""", 200);
        assertThat(call(get("/api/notifications"), customer, null, 200).get(0).get("type").asText())
                .isEqualTo("REVIEW_REQUEST");

        call(post("/api/bookings/" + bookingId + "/review"), owner, review, 404);
        call(post("/api/bookings/" + bookingId + "/review"), customer, """
                {"rating":6}""", 400);
        JsonNode created = call(post("/api/bookings/" + bookingId + "/review"), customer, review, 201);
        assertThat(created.get("customerName").asText()).isEqualTo("Test");
        call(post("/api/bookings/" + bookingId + "/review"), customer, review, 409);

        JsonNode shop = call(get("/api/shops/" + shopId), null, null, 200);
        assertThat(shop.get("averageRating").asDouble()).isEqualTo(4.0);
        assertThat(shop.get("reviewCount").asInt()).isEqualTo(1);
        assertThat(call(get("/api/shops/" + shopId + "/reviews"), null, null, 200).get(0).get("comment").asText())
                .isEqualTo("Great fade");
        assertThat(call(get("/api/bookings/mine"), customer, null, 200).get(0).get("reviewRating").asInt())
                .isEqualTo(4);
        JsonNode results = call(get("/api/shops/search?lat=30.0444&lng=31.2357&radiusKm=1&sort=RATING"), null, null, 200);
        assertThat(results).anySatisfy(r -> {
            assertThat(r.get("id").asLong()).isEqualTo(shopId);
            assertThat(r.get("averageRating").asDouble()).isEqualTo(4.0);
        });
    }

    @Test
    void reportedReview_adminRemovesIt_itNoLongerShowsOrCounts() throws Exception {
        String owner = verifiedOwner("report-owner@test.com");
        String customer = register("report-cust@test.com", "CUSTOMER");
        long shopId = call(post("/api/owner/shops"), owner, shopBody(), 201).get("id").asLong();
        long cutId = addService(owner, shopId, "HAIRCUT", 200);
        long bookingId = call(post("/api/bookings"), customer, bookingBody(shopId, cutId, openTomorrow(owner, shopId)), 201)
                .get("id").asLong();
        call(patch("/api/owner/bookings/" + bookingId + "/status"), owner, """
                {"status":"COMPLETED"}""", 200);
        long reviewId = call(post("/api/bookings/" + bookingId + "/review"), customer, """
                {"rating":1,"comment":"Rude words here"}""", 201).get("id").asLong();

        call(post("/api/shops/reviews/" + reviewId + "/report"), null, null, 401);
        call(post("/api/shops/reviews/" + reviewId + "/report"), owner, null, 204);
        call(get("/api/admin/reviews/reported"), customer, null, 403);

        String admin = adminToken();
        assertThat(call(get("/api/admin/reviews/reported"), admin, null, 200))
                .anySatisfy(r -> assertThat(r.get("id").asLong()).isEqualTo(reviewId));
        call(post("/api/admin/reviews/" + reviewId + "/moderate?hide=true"), admin, null, 204);

        assertThat(call(get("/api/shops/" + shopId + "/reviews"), null, null, 200)).isEmpty();
        assertThat(call(get("/api/shops/" + shopId), null, null, 200).get("reviewCount").asInt()).isZero();
        assertThat(call(get("/api/admin/reviews/reported"), admin, null, 200))
                .noneSatisfy(r -> assertThat(r.get("id").asLong()).isEqualTo(reviewId));
    }

    @Test
    void menAndWomenPackagesAreKeptApart() throws Exception {
        String owner = verifiedOwner("owner5@test.com");
        long menShop = call(post("/api/owner/shops"), owner, shopBody(), 201).get("id").asLong();
        addService(owner, menShop, "MEN_PACKAGE", 600);
        call(post("/api/owner/shops/" + menShop + "/services"), owner, """
                {"category":"WOMEN_PACKAGE","name":"Glow","price":900,"durationMinutes":120}""", 400);

        long unisex = call(post("/api/owner/shops"), owner, shopBody().replace("\"MEN\"", "\"UNISEX\""), 201)
                .get("id").asLong();
        addService(owner, unisex, "MEN_PACKAGE", 600);
        addService(owner, unisex, "WOMEN_PACKAGE", 900);

        JsonNode women = call(get("/api/catalog/categories?audience=WOMEN"), null, null, 200);
        assertThat(women).anySatisfy(c -> {
            assertThat(c.get("code").asText()).isEqualTo("WOMEN_PACKAGE");
            assertThat(c.get("isPackage").asBoolean()).isTrue();
        });
        assertThat(women).noneSatisfy(c -> assertThat(c.get("code").asText()).isEqualTo("MEN_PACKAGE"));

        JsonNode found = call(get("/api/shops/search?lat=30.0444&lng=31.2357&category=WOMEN_PACKAGE"), null, null, 200);
        assertThat(found).anySatisfy(r -> assertThat(r.get("id").asLong()).isEqualTo(unisex));
        assertThat(found).noneSatisfy(r -> assertThat(r.get("id").asLong()).isEqualTo(menShop));

        // Browsing "Men": the unisex shop shows only its men's package, priced from that
        JsonNode forMen = call(get("/api/shops/search?lat=30.0444&lng=31.2357&shopType=MEN"), null, null, 200);
        assertThat(forMen).anySatisfy(r -> {
            assertThat(r.get("id").asLong()).isEqualTo(unisex);
            assertThat(r.get("matchingServices")).allSatisfy(s ->
                    assertThat(s.get("category").asText()).isNotEqualTo("WOMEN_PACKAGE"));
            assertThat(r.get("fromPrice").decimalValue()).isEqualByComparingTo("600");
        });
        call(get("/api/shops/search?lat=30.0444&lng=31.2357&shopType=MEN&category=WOMEN_PACKAGE"), null, null, 200)
                .forEach(r -> assertThat(r.get("id").asLong()).isNotEqualTo(unisex));
    }

    @Test
    void contactLinks_haveTheBookingDetailsInBothLanguages() throws Exception {
        String owner = verifiedOwner("owner-contact@test.com");
        String customer = register("cust-contact@test.com", "CUSTOMER");
        // A shop can't be saved without a valid mobile
        call(post("/api/owner/shops"), owner, shopBody().replace("01012345678", "0223456789"), 400);
        call(post("/api/owner/shops"), owner, shopBody().replace("\"phone\":\"01012345678\",", ""), 400);

        JsonNode shop = call(post("/api/owner/shops"), owner, shopBody(), 201);
        assertThat(shop.get("phone").asText()).isEqualTo("+201012345678");
        long shopId = shop.get("id").asLong();
        long cutId = addService(owner, shopId, "HAIRCUT", 200);
        LocalDate tomorrow = openTomorrow(owner, shopId);

        // Public, with and without what the customer picked
        JsonNode general = call(get("/api/shops/" + shopId + "/contact"), null, null, 200);
        assertThat(general.get("callUrl").asText()).isEqualTo("tel:+201012345678");
        assertThat(general.get("message").asText()).doesNotContain("Service:").doesNotContain("Date:");
        JsonNode picked = call(get("/api/shops/" + shopId + "/contact?serviceIds=" + cutId + "&start=" + tomorrow
                + "T10:00:00"), null, null, 200);
        assertThat(picked.get("message").asText()).contains("Service: HAIRCUT").contains("Time: 10:00 AM");

        long id = call(post("/api/bookings"), customer, bookingBody(shopId, cutId, tomorrow), 201).get("id").asLong();
        for (String lang : new String[]{"en", "ar"}) {
            JsonNode c = call(get("/api/bookings/" + id + "/contact?lang=" + lang), customer, null, 200);
            String message = c.get("message").asText();
            assertThat(message).contains("HAIRCUT").contains(String.valueOf(id))
                    .contains(lang.equals("ar") ? "الوقت: " : "Time: 10:00 AM");
            String url = c.get("whatsappUrl").asText();
            assertThat(url).startsWith("https://wa.me/201012345678?text=").doesNotContain("+").doesNotContain(" ");
            assertThat(java.net.URLDecoder.decode(url.substring(url.indexOf("text=") + 5),
                    java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(message);
        }

        // The message asks about the deposit only after the barber accepts
        assertThat(call(get("/api/bookings/" + id + "/contact"), customer, null, 200).get("message").asText())
                .doesNotContain("deposit");
        assertThat(call(get("/api/bookings/" + id + "/contact?lang=ar"), customer, null, 200).get("message").asText())
                .doesNotContain("عربون");
        call(patch("/api/owner/bookings/" + id + "/status"), owner, """
                {"status":"CONFIRMED"}""", 200);
        assertThat(call(get("/api/bookings/" + id + "/contact"), customer, null, 200).get("message").asText())
                .contains("deposit");
        assertThat(call(get("/api/bookings/" + id + "/contact?lang=ar"), customer, null, 200).get("message").asText())
                .contains("عربون");

        // Only for the customer who booked
        call(get("/api/bookings/" + id + "/contact"), register("cust-contact2@test.com", "CUSTOMER"), null, 404);
        call(get("/api/bookings/" + id + "/contact"), null, null, 401);
    }

    private long confirmed(String owner, String customer, String booking) throws Exception {
        long id = call(post("/api/bookings"), customer, booking, 201).get("id").asLong();
        call(patch("/api/owner/bookings/" + id + "/status"), owner, """
                {"status":"CONFIRMED"}""", 200);
        return id;
    }

    private long addService(String owner, long shopId, String category, int price) throws Exception {
        return call(post("/api/owner/shops/" + shopId + "/services"), owner, """
                {"category":"%s","name":"%s","price":%d,"durationMinutes":30}"""
                .formatted(category, category, price), 201).get("id").asLong();
    }

    private LocalDate openTomorrow(String owner, long shopId) throws Exception {
        LocalDate tomorrow = LocalDate.now(ZoneOffset.UTC).plusDays(1);
        call(put("/api/owner/shops/" + shopId + "/working-hours"), owner, """
                {"days":[{"dayOfWeek":"%s","openTime":"10:00","closeTime":"12:00","closed":false}]}"""
                .formatted(tomorrow.getDayOfWeek()), 200);
        return tomorrow;
    }

    private String bookingBody(long shopId, long serviceId, LocalDate day) {
        return """
                {"shopId":%d,"serviceIds":[%d],"startTime":"%sT10:00:00"}""".formatted(shopId, serviceId, day);
    }

    @Test
    void ownerRegistersShop_customerSearchesAndBooks_slotIsTaken() throws Exception {
        String owner = verifiedOwner("owner1@test.com");
        String customer = register("cust1@test.com", "CUSTOMER");
        String other = register("cust2@test.com", "CUSTOMER");

        // Customers can't manage shops
        call(post("/api/owner/shops"), customer, shopBody(), 403);

        long shopId = call(post("/api/owner/shops"), owner, shopBody(), 201).get("id").asLong();
        long cutId = call(post("/api/owner/shops/" + shopId + "/services"), owner, """
                {"category":"HAIRCUT","name":"Fade","price":45,"durationMinutes":30}""", 201).get("id").asLong();
        long beardId = call(post("/api/owner/shops/" + shopId + "/services"), owner, """
                {"category":"BEARD_STYLING","name":"Beard","price":20,"durationMinutes":15}""", 201).get("id").asLong();

        LocalDate tomorrow = LocalDate.now(ZoneOffset.UTC).plusDays(1);
        String days = """
                {"days":[{"dayOfWeek":"%s","openTime":"10:00","closeTime":"12:00","closed":false}]}"""
                .formatted(tomorrow.getDayOfWeek());
        call(put("/api/owner/shops/" + shopId + "/working-hours"), owner, days, 200);

        // Search by location + budget: haircut under 50 near the shop
        JsonNode results = call(get("/api/shops/search?lat=30.0444&lng=31.2357&radiusKm=5&category=HAIRCUT"
                + "&maxPrice=50&date=" + tomorrow + "&onlyAvailable=true"), null, null, 200);
        assertThat(results).anySatisfy(r -> {
            assertThat(r.get("id").asLong()).isEqualTo(shopId);
            assertThat(r.get("nextFreeSlot").asText()).isEqualTo(tomorrow + "T10:00:00");
        });
        // Budget too low -> shop filtered out
        JsonNode cheap = call(get("/api/shops/search?lat=30.0444&lng=31.2357&category=HAIRCUT&maxPrice=10"),
                null, null, 200);
        assertThat(cheap).noneSatisfy(r -> assertThat(r.get("id").asLong()).isEqualTo(shopId));

        // Slots for haircut + beard = 45 minutes, 10:00-12:00 in 15-minute steps -> 10:00 .. 11:15 = 6 slots
        JsonNode slots = call(get("/api/shops/" + shopId + "/slots?date=" + tomorrow
                + "&serviceIds=" + cutId + "," + beardId), null, null, 200);
        assertThat(slots.get("totalDurationMinutes").asInt()).isEqualTo(45);
        assertThat(slots.get("totalPrice").decimalValue()).isEqualByComparingTo("65");
        assertThat(slots.get("slots")).hasSize(6);

        String booking = """
                {"shopId":%d,"serviceIds":[%d,%d],"startTime":"%sT10:00:00"}"""
                .formatted(shopId, cutId, beardId, tomorrow);
        JsonNode created = call(post("/api/bookings"), customer, booking, 201);
        assertThat(created.get("endTime").asText()).isEqualTo(tomorrow + "T10:45:00");

        // Shop has 1 chair: the same time is gone for everyone else
        call(post("/api/bookings"), other, booking, 409);
        JsonNode after = call(get("/api/shops/" + shopId + "/slots?date=" + tomorrow + "&serviceIds=" + cutId),
                null, null, 200);
        assertThat(after.get("slots").get(0).get("start").asText()).isEqualTo(tomorrow + "T10:45:00");

        // Owner sees it, customer cancels, slot frees up
        JsonNode book = call(get("/api/owner/shops/" + shopId + "/bookings?from=" + tomorrow), owner, null, 200);
        assertThat(book).hasSize(1);
        call(post("/api/bookings/" + created.get("id").asLong() + "/cancel"), customer, null, 200);
        call(post("/api/bookings"), other, booking, 201);
    }

    private String shopBody() {
        return """
                {"name":"We Care - Barber Workshop","shopType":"MEN","phone":"01012345678","city":"Cairo",
                 "latitude":30.0444,"longitude":31.2357,"chairs":1}""";
    }

    @Test
    void barberSignsUpWithLocationAndId_dashboardOpensOnlyAfterApproval() throws Exception {
        // Old JSON sign-up can't create a barber without location and ID
        call(post("/api/auth/register"), null, """
                {"email":"owner6b@test.com","password":"password123","fullName":"Test","role":"SHOP_OWNER"}""", 400);
        // Location and a valid ID are required before any account exists
        mvc.perform(multipart("/api/auth/register/owner").file(idPhoto("front"))
                .param("email", "owner6@test.com").param("password", "password123").param("fullName", "Test")
                .param("address", "12 Brazil St").param("idNumber", "29001011234567")).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/auth/register/owner").file(new MockMultipartFile("front", "id.txt", "text/plain", "x".getBytes()))
                .param("email", "owner6@test.com").param("password", "password123").param("fullName", "Test")
                .param("city", "Cairo").param("address", "12 Brazil St").param("idNumber", "29001011234567"))
                .andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/auth/register/owner")
                .param("email", "owner6@test.com").param("password", "password123").param("fullName", "Test")
                .param("city", "Cairo").param("address", "12 Brazil St").param("idNumber", "29001011234567"))
                .andExpect(status().isBadRequest());
        call(post("/api/auth/login"), null, """
                {"identifier":"owner6@test.com","password":"password123"}""", 401);

        String owner = register("owner6@test.com", "SHOP_OWNER");
        String customer = register("cust11@test.com", "CUSTOMER");
        String admin = adminToken();
        JsonNode me = call(get("/api/auth/me"), owner, null, 200);
        assertThat(me.get("verificationStatus").asText()).isEqualTo("PENDING");
        assertThat(me.get("location").get("city").asText()).isEqualTo("Cairo");

        // Waiting for a moderator: the ID was sent with the form, but the owner dashboard stays shut
        assertThat(call(get("/api/owner/verification"), owner, null, 200).get("status").asText()).isEqualTo("PENDING");
        call(post("/api/owner/shops"), owner, shopBody(), 403);
        call(get("/api/owner/shops"), owner, null, 403);
        mvc.perform(multipart("/api/owner/verification").file(idPhoto("front"))
                .param("idNumber", "29001011234567").header("Authorization", "Bearer " + owner)).andExpect(status().isConflict());
        call(get("/api/admin/verifications"), owner, null, 403);
        call(get("/api/admin/verifications"), customer, null, 403);

        JsonNode queue = call(get("/api/admin/verifications"), admin, null, 200);
        JsonNode mine = null;
        for (JsonNode v : queue) if (v.get("email").asText().equals("owner6@test.com")) mine = v;
        assertThat(mine).isNotNull();
        long vid = mine.get("id").asLong();
        assertThat(mine.get("documents")).hasSize(2);
        assertThat(mine.get("location").get("address").asText()).isEqualTo("12 Brazil St");
        assertThat(mine.get("location").get("area").asText()).isEqualTo("Zamalek");
        mvc.perform(get("/api/admin/verifications/" + vid + "/documents/FRONT").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk());
        assertThat(call(get("/api/notifications"), admin, null, 200))
                .anySatisfy(n -> assertThat(n.get("type").asText()).isEqualTo("VERIFICATION_SUBMITTED"));

        // Rejected: still shut, owner sees why and can send again
        call(post("/api/admin/verifications/" + vid + "/reject"), admin, """
                {"reason":"Photo is blurry"}""", 200);
        JsonNode rejected = call(get("/api/owner/verification"), owner, null, 200);
        assertThat(rejected.get("status").asText()).isEqualTo("REJECTED");
        assertThat(rejected.get("rejectionReason").asText()).isEqualTo("Photo is blurry");
        call(post("/api/owner/shops"), owner, shopBody(), 403);
        call(post("/api/admin/verifications/" + vid + "/approve"), admin, null, 400);
        mvc.perform(multipart("/api/owner/verification").file(new MockMultipartFile("front", "id.txt", "text/plain", "x".getBytes()))
                .param("idNumber", "29001011234567").header("Authorization", "Bearer " + owner)).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/owner/verification").file(idPhoto("front"))
                .param("idNumber", "12").header("Authorization", "Bearer " + owner)).andExpect(status().isBadRequest());

        submitId(owner);
        long second = -1;
        for (JsonNode v : call(get("/api/admin/verifications"), admin, null, 200)) {
            if (v.get("email").asText().equals("owner6@test.com")) second = v.get("id").asLong();
        }
        call(post("/api/admin/verifications/" + second + "/approve"), admin, null, 200);
        assertThat(call(get("/api/notifications"), owner, null, 200))
                .anySatisfy(n -> assertThat(n.get("type").asText()).isEqualTo("VERIFICATION_APPROVED"));

        // Approved: the same token now opens the dashboard at once, and the shop is listed
        long shopId = call(post("/api/owner/shops"), owner, shopBody(), 201).get("id").asLong();
        addService(owner, shopId, "HAIRCUT", 150);
        call(get("/api/shops/" + shopId), null, null, 200);
        assertThat(call(get("/api/auth/me"), owner, null, 200).get("verificationStatus").asText()).isEqualTo("APPROVED");
    }

    @Test
    void adminCanChangeTheirPassword() throws Exception {
        String owner = register("owner7@test.com", "SHOP_OWNER");
        call(post("/api/auth/password"), owner, """
                {"currentPassword":"wrong-one","newPassword":"newpassword123"}""", 400);
        call(post("/api/auth/password"), owner, """
                {"currentPassword":"password123","newPassword":"newpassword123"}""", 200);
        call(post("/api/auth/login"), null, """
                {"identifier":"owner7@test.com","password":"newpassword123"}""", 200);
    }

    /** A shop owner whose ID an admin has approved, so their shops show in search. */
    private String verifiedOwner(String email) throws Exception {
        String owner = register(email, "SHOP_OWNER");
        String admin = adminToken();
        for (JsonNode v : call(get("/api/admin/verifications"), admin, null, 200)) {
            if (v.get("email").asText().equals(email)) {
                call(post("/api/admin/verifications/" + v.get("id").asLong() + "/approve"), admin, null, 200);
            }
        }
        return owner;
    }

    private void submitId(String owner) throws Exception {
        mvc.perform(multipart("/api/owner/verification").file(idPhoto("front")).file(idPhoto("back"))
                        .param("idNumber", "2900 1011 234567").header("Authorization", "Bearer " + owner))
                .andExpect(status().isCreated());
    }

    private static MockMultipartFile idPhoto(String part) {
        return new MockMultipartFile(part, part + ".jpg", "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3});
    }

    /** The dev seed admin. */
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
