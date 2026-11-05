package com.wecare.barber;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wecare.barber.domain.*;
import com.wecare.barber.repo.BookingRepository;
import com.wecare.barber.repo.ShopRepository;
import com.wecare.barber.repo.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Admin reports, the deposit reconciliation list (JSON + CSV) and barber contracts. Admin only, never moderators. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:adminreports;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class AdminReportTest {

    private static final ZoneId CAIRO = ZoneId.of("Africa/Cairo");

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    UserRepository users;
    @Autowired
    ShopRepository shops;
    @Autowired
    BookingRepository bookings;

    @Test
    void summaryCountsUsersShopsBookingsDepositsAndContracts() throws Exception {
        String admin = adminToken();
        // A range nobody else uses, so the booking and deposit numbers are exactly ours.
        String range = "from=2031-03-01&to=2031-03-31";
        JsonNode before = call(get("/api/admin/reports/summary?" + range), admin, null, 200);
        assertThat(before.get("totalBookings").asLong()).isZero();
        assertThat(before.get("currency").asText()).isEqualTo("EGP");

        User owner = owner("sum-owner");
        Shop shop = shop(owner, "Summary Shop", true);
        User cust = customer("sum-cust");
        shop(owner, "Hidden Summary Shop", false);

        booking(shop, cust, LocalDateTime.of(2031, 3, 5, 10, 0), BookingStatus.COMPLETED, DepositStatus.PAID, "50", at(2031, 3, 4, 12), "pm-1");
        booking(shop, cust, LocalDateTime.of(2031, 3, 6, 10, 0), BookingStatus.CANCELLED, DepositStatus.REFUNDED, "40", at(2031, 3, 5, 12), "pm-2");
        booking(shop, cust, LocalDateTime.of(2031, 3, 7, 10, 0), BookingStatus.NO_SHOW, DepositStatus.FORFEITED, "30", at(2031, 3, 6, 12), "pm-3");
        booking(shop, cust, LocalDateTime.of(2031, 3, 8, 10, 0), BookingStatus.NO_SHOW, DepositStatus.VOID, "0", null, null);
        booking(shop, cust, LocalDateTime.of(2031, 3, 9, 10, 0), BookingStatus.PENDING, DepositStatus.NOT_DUE, "0", null, null);
        // Outside the range: not counted
        booking(shop, cust, LocalDateTime.of(2031, 4, 1, 0, 0), BookingStatus.CONFIRMED, DepositStatus.PAID, "99", at(2031, 4, 1, 1), "pm-out");
        // Last minute of the last day (Cairo) is in; Cairo midnight is 22:00 UTC the day before.
        booking(shop, cust, LocalDateTime.of(2031, 3, 31, 23, 59), BookingStatus.CONFIRMED, DepositStatus.PAID, "10",
                LocalDateTime.of(2031, 3, 31, 23, 59).atZone(CAIRO).toInstant(), "pm-edge");

        JsonNode s = call(get("/api/admin/reports/summary?" + range), admin, null, 200);
        assertThat(s.get("from").asText()).isEqualTo("2031-03-01");
        assertThat(s.get("to").asText()).isEqualTo("2031-03-31");
        assertThat(s.get("totalBookings").asLong()).isEqualTo(6);
        assertThat(s.get("bookingsByStatus").get("NO_SHOW").asLong()).isEqualTo(2);
        assertThat(s.get("bookingsByStatus").get("CONFIRMED").asLong()).isEqualTo(1);
        assertThat(s.get("bookingsByStatus").get("COMPLETED").asLong()).isEqualTo(1);
        assertThat(s.get("noShows").asLong()).isEqualTo(2);

        JsonNode d = s.get("deposits");
        assertThat(d.get("collected").get("count").asLong()).isEqualTo(4);
        assertThat(d.get("collected").get("amount").decimalValue()).isEqualByComparingTo("130");
        assertThat(d.get("paid").get("count").asLong()).isEqualTo(2);
        assertThat(d.get("paid").get("amount").decimalValue()).isEqualByComparingTo("60");
        assertThat(d.get("refunded").get("amount").decimalValue()).isEqualByComparingTo("40");
        assertThat(d.get("forfeited").get("count").asLong()).isEqualTo(1);
        assertThat(d.get("forfeited").get("amount").decimalValue()).isEqualByComparingTo("30");

        assertThat(s.get("usersByRole").get("SHOP_OWNER").asLong() - before.get("usersByRole").get("SHOP_OWNER").asLong()).isEqualTo(1);
        assertThat(s.get("usersByRole").get("CUSTOMER").asLong() - before.get("usersByRole").get("CUSTOMER").asLong()).isEqualTo(1);
        assertThat(s.get("totalShops").asLong() - before.get("totalShops").asLong()).isEqualTo(2);
        assertThat(s.get("listedShops").asLong() - before.get("listedShops").asLong()).isEqualTo(1);

        // Contracts: active and expiring are as of today; revenue counts what was paid in the range.
        LocalDate today = LocalDate.now(CAIRO);
        JsonNode beforeC = call(get("/api/admin/reports/summary"), admin, null, 200).get("contracts");
        long expiring = contract(admin, owner.getId(), null, "1000", today.minusDays(300), today.plusDays(10)).get("id").asLong();
        contract(admin, owner.getId(), null, "2000", today.minusDays(10), today.plusDays(300));
        call(post("/api/admin/contracts/" + expiring + "/paid"), admin, "{\"paymentNote\":\"Bank transfer\"}", 200);
        JsonNode c = call(get("/api/admin/reports/summary"), admin, null, 200).get("contracts");
        assertThat(c.get("active").asLong() - beforeC.get("active").asLong()).isEqualTo(2);
        assertThat(c.get("expiringSoon").asLong() - beforeC.get("expiringSoon").asLong()).isEqualTo(1);
        assertThat(c.get("revenueInRange").decimalValue().subtract(beforeC.get("revenueInRange").decimalValue()))
                .isEqualByComparingTo("1000");
        assertThat(c.get("paidInRange").asLong() - beforeC.get("paidInRange").asLong()).isEqualTo(1);

        // Default range is the last 30 days ending today (Cairo)
        JsonNode def = call(get("/api/admin/reports/summary"), admin, null, 200);
        assertThat(def.get("to").asText()).isEqualTo(today.toString());
        assertThat(def.get("from").asText()).isEqualTo(today.minusDays(29).toString());

        call(get("/api/admin/reports/summary?from=2031-03-10&to=2031-03-01"), admin, null, 400);
        call(get("/api/admin/reports/summary?from=not-a-date"), admin, null, 400);
    }

    @Test
    void bookingsListIsPagedNewestFirstAndFiltersByStatus() throws Exception {
        String admin = adminToken();
        User owner = owner("bk-owner");
        Shop shop = shop(owner, "Bookings List Shop", true);
        User cust = customer("bk-cust");
        for (int i = 0; i < 52; i++) {
            booking(shop, cust, LocalDateTime.of(2032, 5, 1, 9, 0).plusHours(i), BookingStatus.CONFIRMED, DepositStatus.NOT_DUE, "0", null, null);
        }
        booking(shop, cust, LocalDateTime.of(2032, 5, 20, 9, 0), BookingStatus.CANCELLED, DepositStatus.VOID, "0", null, null);

        JsonNode p0 = call(get("/api/admin/bookings?from=2032-05-01&to=2032-05-31"), admin, null, 200);
        assertThat(p0.get("totalItems").asLong()).isEqualTo(53);
        assertThat(p0.get("size").asInt()).isEqualTo(50);
        assertThat(p0.get("totalPages").asInt()).isEqualTo(2);
        assertThat(p0.get("items")).hasSize(50);
        JsonNode first = p0.get("items").get(0);
        assertThat(first.get("startTime").asText()).startsWith("2032-05-20T09:00");
        assertThat(first.get("shopName").asText()).isEqualTo("Bookings List Shop");
        assertThat(first.get("customerName").asText()).isEqualTo("bk-cust name");
        assertThat(first.get("customerEmail").asText()).startsWith("bk-cust");
        assertThat(first.get("status").asText()).isEqualTo("CANCELLED");
        assertThat(first.has("depositStatus")).isTrue();
        assertThat(first.has("depositAmount")).isTrue();
        assertThat(first.has("totalPrice")).isTrue();
        assertThat(p0.get("items").get(1).get("startTime").asText())
                .isLessThan(first.get("startTime").asText());

        JsonNode p1 = call(get("/api/admin/bookings?from=2032-05-01&to=2032-05-31&page=1"), admin, null, 200);
        assertThat(p1.get("items")).hasSize(3);

        JsonNode cancelled = call(get("/api/admin/bookings?status=CANCELLED&from=2032-05-01&to=2032-05-31"), admin, null, 200);
        assertThat(cancelled.get("totalItems").asLong()).isEqualTo(1);
        call(get("/api/admin/bookings?status=NOPE"), admin, null, 400);
        call(get("/api/admin/bookings?page=-1"), admin, null, 400);
    }

    @Test
    void paymentsListShowsMoneyThatMovedAndExportsCsv() throws Exception {
        String admin = adminToken();
        User owner = owner("pay-owner");
        Shop shop = shop(owner, "Payments, \"Best\" Shop", true);
        User cust = customer("pay-cust");
        cust.setFullName("=HYPERLINK(\"x\") محمد");
        users.save(cust);
        booking(shop, cust, LocalDateTime.of(2033, 2, 3, 10, 0), BookingStatus.COMPLETED, DepositStatus.PAID, "40", at(2033, 2, 2, 8), "PMB-111");
        booking(shop, cust, LocalDateTime.of(2033, 2, 4, 10, 0), BookingStatus.CANCELLED, DepositStatus.REFUNDED, "45", at(2033, 2, 3, 8), "PMB-222");
        booking(shop, cust, LocalDateTime.of(2033, 2, 5, 10, 0), BookingStatus.NO_SHOW, DepositStatus.FORFEITED, "50", at(2033, 2, 4, 8), "PMB-333");
        booking(shop, cust, LocalDateTime.of(2033, 2, 6, 10, 0), BookingStatus.CONFIRMED, DepositStatus.DUE, "50", null, null);
        booking(shop, cust, LocalDateTime.of(2033, 2, 7, 10, 0), BookingStatus.CANCELLED, DepositStatus.VOID, "50", null, null);

        JsonNode page = call(get("/api/admin/payments?from=2033-02-01&to=2033-02-28"), admin, null, 200);
        assertThat(page.get("totalItems").asLong()).isEqualTo(3);
        JsonNode newest = page.get("items").get(0);
        assertThat(newest.get("paymentReference").asText()).isEqualTo("PMB-333");
        assertThat(newest.get("depositStatus").asText()).isEqualTo("FORFEITED");
        assertThat(newest.get("amount").decimalValue()).isEqualByComparingTo("50");
        assertThat(newest.get("paidAt").asText()).startsWith("2033-02-04T08:00");
        assertThat(page.get("items").get(2).get("paymentReference").asText()).isEqualTo("PMB-111");

        for (String url : new String[]{"/api/admin/payments?format=csv&from=2033-02-01&to=2033-02-28",
                "/api/admin/payments.csv?from=2033-02-01&to=2033-02-28"}) {
            MvcResult res = mvc.perform(get(url).header("Authorization", "Bearer " + admin))
                    .andExpect(status().isOk()).andReturn();
            assertThat(res.getResponse().getContentType()).startsWith("text/csv");
            assertThat(res.getResponse().getHeader("Content-Disposition"))
                    .contains("attachment").contains("wecare-payments-2033-02-01-to-2033-02-28.csv");
            String csv = new String(res.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
            assertThat(csv).startsWith("﻿\"Booking ID\"");
            String[] lines = csv.split("\r\n");
            assertThat(lines).hasSize(4); // header + 3
            assertThat(lines[1]).contains("\"PMB-333\"").contains("\"FORFEITED\"").contains("\"50.00\"")
                    .contains("\"2033-02-04 10:00\"") // 08:00 UTC is 10:00 in Cairo
                    .contains("\"Payments, \"\"Best\"\" Shop\"")
                    .contains("\"'=HYPERLINK(\"\"x\"\") محمد\"");
        }
        call(get("/api/admin/payments?format=xml"), admin, null, 400);
    }

    @Test
    void contractsCreateValidateUpdateMarkPaidAndFilter() throws Exception {
        String admin = adminToken();
        User owner = owner("ctr-owner");
        Shop shop = shop(owner, "Contract Shop", true);
        User otherOwner = owner("ctr-other");
        Shop otherShop = shop(otherOwner, "Other Contract Shop", true);
        User cust = customer("ctr-cust");
        LocalDate today = LocalDate.now(CAIRO);

        // Validation
        call(post("/api/admin/contracts"), admin, body(cust.getId(), null, "1000", today, today.plusYears(1)), 400);
        call(post("/api/admin/contracts"), admin, body(owner.getId(), null, "1000", today, today), 400);
        call(post("/api/admin/contracts"), admin, body(owner.getId(), null, "1000", today, today.minusDays(1)), 400);
        call(post("/api/admin/contracts"), admin, body(owner.getId(), null, "-1", today, today.plusYears(1)), 400);
        call(post("/api/admin/contracts"), admin, body(owner.getId(), otherShop.getId(), "1000", today, today.plusYears(1)), 400);
        call(post("/api/admin/contracts"), admin, body(99999999L, null, "1000", today, today.plusYears(1)), 404);
        call(post("/api/admin/contracts"), admin, "{\"ownerId\":" + owner.getId() + "}", 400);

        // Create: ends in 20 days, so it's expiring
        JsonNode c = contract(admin, owner.getId(), shop.getId(), "0", today.minusDays(345), today.plusDays(20));
        long id = c.get("id").asLong();
        assertThat(c.get("ownerName").asText()).isEqualTo("ctr-owner name");
        assertThat(c.get("ownerEmail").asText()).startsWith("ctr-owner");
        assertThat(c.get("shopName").asText()).isEqualTo("Contract Shop");
        assertThat(c.get("feeEgp").decimalValue()).isEqualByComparingTo("0");
        assertThat(c.get("paid").asBoolean()).isFalse();
        assertThat(c.get("daysLeft").asLong()).isEqualTo(20);
        assertThat(c.get("state").asText()).isEqualTo("EXPIRING");

        JsonNode expired = contract(admin, otherOwner.getId(), null, "5000", today.minusYears(1).minusDays(5), today.minusDays(5));
        assertThat(expired.get("state").asText()).isEqualTo("EXPIRED");
        assertThat(expired.get("daysLeft").asLong()).isEqualTo(-5);
        JsonNode longOne = contract(admin, otherOwner.getId(), null, "6000", today, today.plusYears(1));
        assertThat(longOne.get("state").asText()).isEqualTo("ACTIVE");

        assertThat(ids(call(get("/api/admin/contracts?status=expiring"), admin, null, 200)))
                .contains(id).doesNotContain(expired.get("id").asLong(), longOne.get("id").asLong());
        assertThat(ids(call(get("/api/admin/contracts?status=active"), admin, null, 200)))
                .contains(id, longOne.get("id").asLong()).doesNotContain(expired.get("id").asLong());
        assertThat(ids(call(get("/api/admin/contracts?status=expired"), admin, null, 200)))
                .contains(expired.get("id").asLong()).doesNotContain(id);
        assertThat(ids(call(get("/api/admin/contracts?status=unpaid"), admin, null, 200))).contains(id);
        assertThat(ids(call(get("/api/admin/contracts"), admin, null, 200))).contains(id, expired.get("id").asLong());
        call(get("/api/admin/contracts?status=bogus"), admin, null, 400);

        // Update: renew for a year, no shop
        JsonNode updated = call(put("/api/admin/contracts/" + id), admin,
                body(owner.getId(), null, "12000.50", today, today.plusYears(1)), 200);
        assertThat(updated.get("feeEgp").decimalValue()).isEqualByComparingTo("12000.50");
        assertThat(updated.get("shopId").isNull()).isTrue();
        assertThat(updated.get("state").asText()).isEqualTo("ACTIVE");
        call(put("/api/admin/contracts/" + id), admin, body(owner.getId(), null, "1", today, today.minusDays(3)), 400);
        call(put("/api/admin/contracts/99999999"), admin, body(owner.getId(), null, "1", today, today.plusDays(3)), 404);

        // Mark paid
        JsonNode paid = call(post("/api/admin/contracts/" + id + "/paid"), admin, "{\"paymentNote\":\"Cash, receipt 041\"}", 200);
        assertThat(paid.get("paid").asBoolean()).isTrue();
        assertThat(paid.get("paidAt").isNull()).isFalse();
        assertThat(paid.get("paymentNote").asText()).isEqualTo("Cash, receipt 041");
        call(post("/api/admin/contracts/" + id + "/paid"), admin, null, 409);
        assertThat(ids(call(get("/api/admin/contracts?status=unpaid"), admin, null, 200))).doesNotContain(id);
        call(post("/api/admin/contracts/" + longOne.get("id").asLong() + "/paid"), admin, null, 200);

        // Owner picker lists shop owners with their shops, never customers
        JsonNode owners = call(get("/api/admin/contracts/owners"), admin, null, 200);
        assertThat(owners).anySatisfy(o -> {
            assertThat(o.get("id").asLong()).isEqualTo(owner.getId());
            assertThat(o.get("shops").get(0).get("name").asText()).isEqualTo("Contract Shop");
        });
        assertThat(owners).noneSatisfy(o -> assertThat(o.get("id").asLong()).isEqualTo(cust.getId()));
    }

    @Test
    void moderatorsAndCustomersCannotSeeReportsOrContracts() throws Exception {
        String admin = adminToken();
        String custToken = register("rep-cust-" + UUID.randomUUID().toString().substring(0, 8) + "@test.com");
        String modEmail = "rep-mod-" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
        String modReg = register(modEmail);
        long modId = call(get("/api/auth/me"), modReg, null, 200).get("id").asLong();
        call(patch("/api/admin/users/" + modId + "/role?role=MODERATOR"), admin, null, 200);
        String mod = login(modEmail);
        // Sanity: the moderator can still do moderator work
        call(get("/api/admin/verifications"), mod, null, 200);

        User owner = owner("sec-owner");
        long contractId = contract(admin, owner.getId(), null, "100", LocalDate.of(2030, 1, 1), LocalDate.of(2031, 1, 1)).get("id").asLong();
        String create = body(owner.getId(), null, "100", LocalDate.of(2030, 1, 1), LocalDate.of(2031, 1, 1));

        for (String token : new String[]{mod, custToken}) {
            call(get("/api/admin/reports/summary"), token, null, 403);
            call(get("/api/admin/bookings"), token, null, 403);
            call(get("/api/admin/payments"), token, null, 403);
            call(get("/api/admin/payments?format=csv"), token, null, 403);
            call(get("/api/admin/payments.csv"), token, null, 403);
            call(get("/api/admin/contracts"), token, null, 403);
            call(get("/api/admin/contracts/owners"), token, null, 403);
            call(post("/api/admin/contracts"), token, create, 403);
            call(put("/api/admin/contracts/" + contractId), token, create, 403);
            call(post("/api/admin/contracts/" + contractId + "/paid"), token, null, 403);
        }
        call(get("/api/admin/reports/summary"), null, null, 401);
        call(get("/api/admin/payments.csv"), null, null, 401);
    }

    // ---------- helpers ----------

    private static Instant at(int y, int m, int d, int hourUtc) {
        return LocalDateTime.of(y, m, d, hourUtc, 0).toInstant(ZoneOffset.UTC);
    }

    private User owner(String prefix) {
        User u = new User(unique(prefix), "x", prefix + " name", null, Role.SHOP_OWNER);
        u.setVerificationStatus(VerificationStatus.APPROVED);
        return users.save(u);
    }

    private User customer(String prefix) {
        return users.save(new User(unique(prefix), "x", prefix + " name", null, Role.CUSTOMER));
    }

    private static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
    }

    private Shop shop(User owner, String name, boolean active) {
        Shop s = new Shop(owner, name);
        s.setTimeZone("Africa/Cairo");
        s.setCity("Cairo");
        s.setLatitude(30.0444);
        s.setLongitude(31.2357);
        s.setActive(active);
        return shops.save(s);
    }

    private void booking(Shop shop, User customer, LocalDateTime start, BookingStatus status, DepositStatus deposit,
                         String amount, Instant paidAt, String ref) {
        Booking b = new Booking(shop, customer);
        b.setStartTime(start);
        b.setEndTime(start.plusMinutes(30));
        b.setTotalPrice(new BigDecimal("200"));
        b.setStatus(status);
        b.setDepositStatus(deposit);
        b.setDepositAmount(new BigDecimal(amount));
        b.setDepositPaidAt(paidAt);
        b.setPaymentReference(ref);
        if (ref != null) b.setPaymentMethod(PaymentMethod.VISA);
        bookings.save(b);
    }

    private JsonNode contract(String admin, Long ownerId, Long shopId, String fee, LocalDate start, LocalDate end) throws Exception {
        return call(post("/api/admin/contracts"), admin, body(ownerId, shopId, fee, start, end), 201);
    }

    private static String body(Long ownerId, Long shopId, String fee, LocalDate start, LocalDate end) {
        return """
                {"ownerId":%d,"shopId":%s,"feeEgp":%s,"startDate":"%s","endDate":"%s","notes":"Yearly plan"}"""
                .formatted(ownerId, shopId == null ? "null" : shopId.toString(), fee, start, end);
    }

    private static java.util.List<Long> ids(JsonNode list) {
        java.util.List<Long> out = new java.util.ArrayList<>();
        list.forEach(n -> out.add(n.get("id").asLong()));
        return out;
    }

    private String adminToken() throws Exception {
        return login("admin@wecare.app");
    }

    private String login(String identifier) throws Exception {
        return call(post("/api/auth/login"), null, """
                {"identifier":"%s","password":"password123"}""".formatted(identifier), 200).get("token").asText();
    }

    private String register(String email) throws Exception {
        return call(post("/api/auth/register"), null, """
                {"email":"%s","password":"password123","fullName":"Test","role":"CUSTOMER"}""".formatted(email), 201)
                .get("token").asText();
    }

    private JsonNode call(MockHttpServletRequestBuilder req, String token, String body, int expected) throws Exception {
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        String res = mvc.perform(req).andExpect(status().is(expected)).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        if (res.isEmpty()) return null;
        try {
            return json.readTree(res);
        } catch (Exception e) {
            return null; // CSV
        }
    }
}
