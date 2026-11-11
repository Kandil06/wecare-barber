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

/** Payment-link mode: customers pay the booking fee on a fixed Paymob page and the admin marks it paid by hand. */
@SpringBootTest(properties = {
        "app.payments.provider=link",
        "app.payments.link.url=https://accept.paymob.com/payme/we-care",
        "spring.datasource.url=jdbc:h2:mem:paymentlink;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class PaymentLinkTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;

    @Test
    void customerGetsTheLink_feeStaysDueUntilAdminMarksItPaid() throws Exception {
        JsonNode cfg = call(get("/api/config/app"), null, null, 200);
        assertThat(cfg.get("paymentsEnabled").asBoolean()).isTrue();
        assertThat(cfg.get("paymentProvider").asText()).isEqualTo("link");

        String owner = register("pl-owner@test.com", "SHOP_OWNER");
        String admin = call(post("/api/auth/login"), null, """
                {"identifier":"admin@wecare.app","password":"password123"}""", 200).get("token").asText();
        for (JsonNode v : call(get("/api/admin/verifications"), admin, null, 200)) {
            call(post("/api/admin/verifications/" + v.get("id").asLong() + "/approve"), admin, null, 200);
        }
        long shopId = call(post("/api/owner/shops"), owner, """
                {"name":"Pay Link","shopType":"MEN","city":"Cairo",
                 "latitude":30.0444,"longitude":31.2357,"chairs":1}""", 201).get("id").asLong();
        long cutId = call(post("/api/owner/shops/" + shopId + "/services"), owner, """
                {"category":"HAIRCUT","name":"Cut","price":200,"durationMinutes":30}""", 201).get("id").asLong();
        LocalDate day = LocalDate.now(ZoneOffset.UTC).plusDays(1);
        call(put("/api/owner/shops/" + shopId + "/working-hours"), owner, """
                {"days":[{"dayOfWeek":"%s","openTime":"10:00","closeTime":"12:00","closed":false}]}"""
                .formatted(day.getDayOfWeek()), 200);

        String customer = register("pl-cust@test.com", "CUSTOMER");
        JsonNode booking = call(post("/api/bookings"), customer, """
                {"shopId":%d,"serviceIds":[%d],"startTime":"%sT10:00:00"}""".formatted(shopId, cutId, day), 201);
        assertThat(booking.get("depositAmount").decimalValue()).isPositive();
        long bookingId = booking.get("id").asLong();

        // Not payable, and not markable, before the barber confirms
        call(post("/api/admin/bookings/" + bookingId + "/deposit-paid"), admin, "{}", 400);
        call(patch("/api/owner/bookings/" + bookingId + "/status"), owner, """
                {"status":"CONFIRMED"}""", 200);

        // No method needed: the customer picks how to pay on the Paymob page
        JsonNode paid = call(post("/api/bookings/" + bookingId + "/deposit"), customer, "{}", 200);
        assertThat(paid.get("checkoutUrl").asText()).isEqualTo("https://accept.paymob.com/payme/we-care");
        assertThat(paid.get("depositStatus").asText()).isEqualTo("DUE");

        // Only the admin can mark it paid
        call(post("/api/admin/bookings/" + bookingId + "/deposit-paid"), customer, "{}", 403);
        call(post("/api/admin/bookings/" + bookingId + "/deposit-paid"), owner, "{}", 403);
        JsonNode marked = call(post("/api/admin/bookings/" + bookingId + "/deposit-paid"), admin, """
                {"reference":"TX-123456"}""", 200);
        assertThat(marked.get("depositStatus").asText()).isEqualTo("PAID");
        call(post("/api/admin/bookings/" + bookingId + "/deposit-paid"), admin, "{}", 400);

        JsonNode payments = call(get("/api/admin/payments"), admin, null, 200);
        assertThat(payments.get("items")).anySatisfy(r -> {
            assertThat(r.get("bookingId").asLong()).isEqualTo(bookingId);
            assertThat(r.get("paymentReference").asText()).isEqualTo("TX-123456");
        });
        call(post("/api/admin/bookings/999999/deposit-paid"), admin, "{}", 404);
    }

    private static MockMultipartFile idPhoto(String part) {
        return new MockMultipartFile(part, part + ".jpg", "image/jpeg", new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3});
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
