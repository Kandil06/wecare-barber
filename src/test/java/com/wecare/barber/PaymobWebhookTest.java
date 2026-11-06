package com.wecare.barber;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.PaymentMethod;
import com.wecare.barber.repo.BookingRepository;
import com.wecare.barber.service.payment.CheckoutPaymentGateway;
import com.wecare.barber.service.payment.PaymobHmac;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Hosted checkout end to end, with a stand-in for Paymob's HTTP API: paying returns the checkout page, only a webhook
 * with a valid HMAC for the right amount marks the deposit paid, and a repeated webhook changes nothing.
 */
@SpringBootTest(properties = {"app.payments.provider=none", "app.payments.paymob.hmac-secret=" + PaymobWebhookTest.SECRET})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class PaymobWebhookTest {

    static final String SECRET = "webhook-test-secret";

    /** Plays Paymob: hands out a checkout URL and records refunds. */
    static class FakeCheckout implements CheckoutPaymentGateway {
        final List<String> refunds = new ArrayList<>();

        @Override
        public String startCheckout(Booking booking, PaymentMethod method, String reference) {
            return "https://accept.paymob.com/unifiedcheckout/?publicKey=pk&clientSecret=cs-" + reference;
        }

        @Override
        public void refund(String reference, BigDecimal amount) {
            refunds.add(reference + ":" + amount);
        }
    }

    @TestConfiguration
    static class Config {
        @Bean
        FakeCheckout fakeCheckout() {
            return new FakeCheckout();
        }
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    BookingRepository bookings;
    @Autowired
    FakeCheckout fake;

    @Test
    void webhookWithValidHmacMarksDepositPaidOnce() throws Exception {
        String owner = verifiedOwner("paymob-owner1@test.com");
        String customer = register("paymob-cust1@test.com", "CUSTOMER");
        long bookingId = confirmedBooking(owner, customer, 500);
        fake.refunds.clear();

        JsonNode started = call(post("/api/bookings/" + bookingId + "/deposit"), customer, """
                {"method":"VISA"}""", 200);
        assertThat(started.get("depositStatus").asText()).isEqualTo("DUE");
        assertThat(started.get("depositAmount").decimalValue()).isEqualByComparingTo("52");
        String ref = bookings.findById(bookingId).orElseThrow().getPaymentCheckoutRef();
        assertThat(ref).matches("WC-" + bookingId + "-[0-9a-f]{24}");
        assertThat(started.get("checkoutUrl").asText()).endsWith("clientSecret=cs-" + ref);

        // Return page before the webhook: still confirming, nothing trusted from the query string
        assertThat(page("/payments/paymob/return?ref=" + ref + "&success=true")).contains("جارٍ تأكيد الدفع");

        Map<String, Object> obj = transaction(ref, 5200, true, 555001);

        // Bad and missing HMAC: 401, nothing changes
        webhook(obj, "deadbeef", 401);
        webhook(obj, null, 401);
        Map<String, Object> tampered = transaction(ref, 5200, true, 555001);
        webhook(tampered, PaymobHmac.sign(transaction(ref, 1, true, 555001), SECRET), 401);
        assertThat(bookings.findById(bookingId).orElseThrow().getDepositStatus().name()).isEqualTo("DUE");

        // Failed payment with valid HMAC: acknowledged, still due
        Map<String, Object> failed = transaction(ref, 5200, false, 555000);
        webhook(failed, PaymobHmac.sign(failed, SECRET), 200);
        assertThat(bookings.findById(bookingId).orElseThrow().getDepositStatus().name()).isEqualTo("DUE");
        assertThat(page("/payments/paymob/return?ref=" + ref + "&success=false")).contains("لم تتم عملية الدفع");

        // Wrong amount with valid HMAC: not marked paid
        Map<String, Object> wrongAmount = transaction(ref, 100, true, 555002);
        webhook(wrongAmount, PaymobHmac.sign(wrongAmount, SECRET), 200);
        assertThat(bookings.findById(bookingId).orElseThrow().getDepositStatus().name()).isEqualTo("DUE");

        // The real one, twice (Paymob retries): paid once, reference kept
        String hmac = PaymobHmac.sign(obj, SECRET);
        webhook(obj, hmac, 200);
        webhook(obj, hmac, 200);
        Booking paid = bookings.findById(bookingId).orElseThrow();
        assertThat(paid.getDepositStatus().name()).isEqualTo("PAID");
        assertThat(paid.getPaymentReference()).isEqualTo("555001");
        assertThat(paid.getPaymentMethod()).isEqualTo(PaymentMethod.VISA);
        assertThat(paid.getDepositPaidAt()).isNotNull();
        assertThat(fake.refunds).isEmpty();

        // Can't start another payment; return page shows paid; unknown refs show nothing
        call(post("/api/bookings/" + bookingId + "/deposit"), customer, """
                {"method":"VISA"}""", 400);
        assertThat(page("/payments/paymob/return?ref=" + ref)).contains("تم دفع العربون");
        assertThat(page("/payments/paymob/return?ref=WC-" + bookingId + "-000000000000000000000000"))
                .contains("لم نجد");

        // Customer cancels early: refund goes to Paymob with the transaction id
        call(post("/api/bookings/" + bookingId + "/cancel"), customer, null, 200);
        assertThat(fake.refunds).containsExactly("555001:52.00");
    }

    @Test
    void paymentArrivingForACancelledBookingIsRefunded() throws Exception {
        String owner = verifiedOwner("paymob-owner2@test.com");
        String customer = register("paymob-cust2@test.com", "CUSTOMER");
        long bookingId = confirmedBooking(owner, customer, 250);
        fake.refunds.clear();
        call(post("/api/bookings/" + bookingId + "/deposit"), customer, """
                {"method":"WALLET"}""", 200);
        String ref = bookings.findById(bookingId).orElseThrow().getPaymentCheckoutRef();
        call(post("/api/bookings/" + bookingId + "/cancel"), customer, null, 200);

        Map<String, Object> obj = transaction(ref, 3100, true, 777001);
        webhook(obj, PaymobHmac.sign(obj, SECRET), 200);

        Booking b = bookings.findById(bookingId).orElseThrow();
        assertThat(b.getDepositStatus().name()).isEqualTo("VOID");
        assertThat(fake.refunds).containsExactly("777001:31.00");
    }

    @Test
    void webhookIsPublicButReturns401WithoutAValidSignature() throws Exception {
        mvc.perform(post("/api/payments/paymob/webhook?hmac=bad").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"TRANSACTION\",\"obj\":{\"id\":1,\"success\":true}}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/payments/paymob/webhook").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    // ---------- helpers ----------

    private static Map<String, Object> transaction(String ref, long cents, boolean success, long txId) {
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("id", 900000 + txId);
        order.put("merchant_order_id", ref);
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("pan", "2346");
        source.put("sub_type", "MasterCard");
        source.put("type", "card");
        Map<String, Object> obj = new LinkedHashMap<>();
        obj.put("id", txId);
        obj.put("pending", false);
        obj.put("amount_cents", cents);
        obj.put("success", success);
        obj.put("is_auth", false);
        obj.put("is_capture", false);
        obj.put("is_standalone_payment", true);
        obj.put("is_voided", false);
        obj.put("is_refunded", false);
        obj.put("is_3d_secure", true);
        obj.put("integration_id", 111);
        obj.put("has_parent_transaction", false);
        obj.put("order", order);
        obj.put("created_at", "2026-11-04T23:10:00.000000");
        obj.put("currency", "EGP");
        obj.put("source_data", source);
        obj.put("error_occured", false);
        obj.put("owner", 302852);
        return obj;
    }

    private void webhook(Map<String, Object> obj, String hmac, int expected) throws Exception {
        String body = json.writeValueAsString(Map.of("type", "TRANSACTION", "obj", obj));
        var req = post("/api/payments/paymob/webhook").contentType(MediaType.APPLICATION_JSON).content(body);
        if (hmac != null) req.param("hmac", hmac);
        mvc.perform(req).andExpect(status().is(expected));
    }

    private String page(String url) throws Exception {
        var res = mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse();
        res.setCharacterEncoding("UTF-8");
        return res.getContentAsString();
    }

    private long confirmedBooking(String owner, String customer, int price) throws Exception {
        long shopId = call(post("/api/owner/shops"), owner, """
                {"name":"Paymob Test Shop","shopType":"MEN","city":"Cairo",
                 "latitude":30.0444,"longitude":31.2357,"chairs":1}""", 201).get("id").asLong();
        long cutId = call(post("/api/owner/shops/" + shopId + "/services"), owner, """
                {"category":"HAIRCUT","name":"Cut","price":%d,"durationMinutes":30}""".formatted(price), 201)
                .get("id").asLong();
        LocalDate tomorrow = LocalDate.now(ZoneOffset.UTC).plusDays(1);
        call(put("/api/owner/shops/" + shopId + "/working-hours"), owner, """
                {"days":[{"dayOfWeek":"%s","openTime":"10:00","closeTime":"12:00","closed":false}]}"""
                .formatted(tomorrow.getDayOfWeek()), 200);
        long id = call(post("/api/bookings"), customer, """
                {"shopId":%d,"serviceIds":[%d],"startTime":"%sT10:00:00"}""".formatted(shopId, cutId, tomorrow), 201)
                .get("id").asLong();
        call(patch("/api/owner/bookings/" + id + "/status"), owner, """
                {"status":"CONFIRMED"}""", 200);
        return id;
    }

    private String verifiedOwner(String email) throws Exception {
        // Barber sign-up sends location and ID together; the account then waits for approval.
        String res = mvc.perform(multipart("/api/auth/register/owner").file(idPhoto("front")).file(idPhoto("back"))
                        .param("email", email).param("password", "password123").param("fullName", "Test")
                        .param("city", "Cairo").param("address", "12 Brazil St").param("idNumber", "2900 1011 234567"))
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

    private String register(String email, String role) throws Exception {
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
