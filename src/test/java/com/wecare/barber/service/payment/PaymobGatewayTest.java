package com.wecare.barber.service.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.Role;
import com.wecare.barber.domain.Shop;
import com.wecare.barber.domain.User;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class PaymobGatewayTest {

    final ObjectMapper json = new ObjectMapper();
    final PaymobSettings settings = new PaymobSettings("https://accept.paymob.com/", "sk_test_secret", "pk_test_public",
            "hmac", "111, 222", "https://wecare.example/");

    private Booking booking() {
        Shop shop = mock(Shop.class);
        when(shop.getName()).thenReturn("We Care Zamalek");
        User customer = mock(User.class);
        when(customer.getFullName()).thenReturn("Omar Ali Hassan");
        when(customer.getEmail()).thenReturn("omar@example.com");
        when(customer.getPhone()).thenReturn(null);
        Booking b = mock(Booking.class);
        when(b.getId()).thenReturn(42L);
        when(b.getShop()).thenReturn(shop);
        when(b.getCustomer()).thenReturn(customer);
        when(b.getDepositAmount()).thenReturn(new BigDecimal("100.50"));
        return b;
    }

    @Test
    void startCheckout_postsTheIntention_andReturnsTheUnifiedCheckoutUrl() throws Exception {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        PaymobGateway gateway = new PaymobGateway(settings, builder, "EGP", true);
        String ref = "WC-42-0123456789abcdef01234567";

        server.expect(requestTo("https://accept.paymob.com/v1/intention/"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Token sk_test_secret"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(request -> {
                    JsonNode body = json.readTree(request.getBody().toString());
                    assertThat(body.get("amount").asLong()).isEqualTo(10050);
                    assertThat(body.get("currency").asText()).isEqualTo("EGP");
                    assertThat(body.get("payment_methods").toString()).isEqualTo("[111,222]");
                    assertThat(body.get("items")).hasSize(1);
                    assertThat(body.get("items").get(0).get("amount").asLong()).isEqualTo(10050);
                    assertThat(body.get("items").get(0).get("quantity").asInt()).isEqualTo(1);
                    JsonNode billing = body.get("billing_data");
                    assertThat(billing.get("first_name").asText()).isEqualTo("Omar");
                    assertThat(billing.get("last_name").asText()).isEqualTo("Ali Hassan");
                    assertThat(billing.get("email").asText()).isEqualTo("omar@example.com");
                    assertThat(billing.get("phone_number").asText()).isEqualTo("NA");
                    assertThat(billing.get("street").asText()).isEqualTo("NA");
                    assertThat(body.get("special_reference").asText()).isEqualTo(ref);
                    assertThat(body.get("notification_url").asText())
                            .isEqualTo("https://wecare.example/api/payments/paymob/webhook");
                    assertThat(body.get("redirection_url").asText())
                            .isEqualTo("https://wecare.example/payments/paymob/return?ref=" + ref);
                })
                .andRespond(withSuccess("{\"id\":\"pi_test_1\",\"client_secret\":\"egy_csk_test+1/2\"}",
                        MediaType.APPLICATION_JSON));

        String url = gateway.startCheckout(booking(), com.wecare.barber.domain.PaymentMethod.VISA, ref);

        assertThat(url).isEqualTo("https://accept.paymob.com/unifiedcheckout/?publicKey=pk_test_public"
                + "&clientSecret=egy_csk_test%2B1%2F2");
        server.verify();
    }

    @Test
    void rejectedIntention_isAPaymentFailure_withoutLeakingKeys() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        PaymobGateway gateway = new PaymobGateway(settings, builder, "EGP", true);
        server.expect(requestTo("https://accept.paymob.com/v1/intention/"))
                .andRespond(withBadRequest().body("{\"detail\":\"bad integration\"}").contentType(MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> gateway.startCheckout(booking(), com.wecare.barber.domain.PaymentMethod.VISA, "WC-42-x"))
                .isInstanceOf(PaymentGateway.PaymentFailedException.class)
                .hasMessageNotContaining("sk_test_secret");
    }

    @Test
    void refund_postsTransactionAndCents() throws Exception {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        PaymobGateway gateway = new PaymobGateway(settings, builder, "EGP", true);
        server.expect(requestTo("https://accept.paymob.com/api/acceptance/void_refund/refund"))
                .andExpect(header("Authorization", "Token sk_test_secret"))
                .andExpect(content().json("{\"transaction_id\":192036465,\"amount_cents\":10000}"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        gateway.refund("192036465", new BigDecimal("100"));
        server.verify();
    }

    @Test
    void missingSettingsStopStartup_namingThemButNotValues() {
        PaymobSettings empty = new PaymobSettings("", "", "pk_visible?", "", "", "");
        assertThatThrownBy(() -> new PaymobGateway(empty, RestClient.builder(), "EGP", true))
                .hasMessageContaining("PAYMOB_SECRET_KEY").hasMessageContaining("PAYMOB_HMAC_SECRET")
                .hasMessageContaining("PAYMOB_INTEGRATION_IDS").hasMessageContaining("APP_PUBLIC_URL")
                .hasMessageNotContaining("pk_visible");
        assertThat(settings.toString()).doesNotContain("sk_test_secret").doesNotContain("pk_test_public");
        assertThat(ReflectionTestUtils.getField(settings, "baseUrl")).isEqualTo("https://accept.paymob.com");
    }
}
