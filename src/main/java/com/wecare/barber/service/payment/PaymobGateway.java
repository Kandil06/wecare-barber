package com.wecare.barber.service.payment;

import com.fasterxml.jackson.databind.JsonNode;
import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.PaymentMethod;
import com.wecare.barber.domain.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Paymob (Egypt) through its Intention API and Unified Checkout page. Selected with PAYMENT_PROVIDER=paymob.
 * The customer pays on accept.paymob.com; {@code PaymobWebhookService} marks the deposit paid when Paymob's signed
 * webhook arrives. Keys come from the PAYMOB_* environment variables and are never logged.
 */
@Component
@ConditionalOnProperty(name = "app.payments.provider", havingValue = "paymob")
public class PaymobGateway implements CheckoutPaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(PaymobGateway.class);
    static final String NA = "NA";

    private final PaymobSettings settings;
    private final RestClient http;
    private final String currency;

    @org.springframework.beans.factory.annotation.Autowired
    public PaymobGateway(PaymobSettings settings, RestClient.Builder builder,
                         @Value("${app.region.currency:EGP}") String currency) {
        this(settings, builder.requestFactory(timeouts()), currency, true);
    }

    /** For tests: the builder may already be bound to a mock server. */
    PaymobGateway(PaymobSettings settings, RestClient.Builder builder, String currency, boolean checkSettings) {
        if (checkSettings && !settings.missing().isEmpty()) {
            throw new IllegalStateException("PAYMENT_PROVIDER=paymob but these settings are missing: "
                    + String.join(", ", settings.missing()));
        }
        this.settings = settings;
        this.currency = currency;
        this.http = builder.baseUrl(settings.baseUrl()).build();
        log.info("Paymob payments on ({})", settings);
    }

    private static SimpleClientHttpRequestFactory timeouts() {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(Duration.ofSeconds(10));
        f.setReadTimeout(Duration.ofSeconds(30));
        return f;
    }

    @Override
    public String startCheckout(Booking b, PaymentMethod method, String reference) {
        Map<String, Object> body = intentionBody(b, reference);
        JsonNode res;
        try {
            res = http.post().uri("/v1/intention/")
                    .header(HttpHeaders.AUTHORIZATION, "Token " + settings.secretKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            // Paymob's error body explains what it rejected; it never contains our keys.
            log.warn("Paymob intention for booking {} failed: HTTP {} {}", b.getId(), e.getStatusCode().value(),
                    truncate(e.getResponseBodyAsString(), 500));
            throw new PaymentFailedException("the payment page could not be opened, please try again");
        } catch (RestClientException e) {
            log.warn("Paymob intention for booking {} failed: {}", b.getId(), e.getMessage());
            throw new PaymentFailedException("the payment service is not reachable, please try again");
        }
        String clientSecret = res == null ? null : res.path("client_secret").asText(null);
        if (clientSecret == null || clientSecret.isBlank()) {
            log.warn("Paymob intention for booking {} returned no client_secret", b.getId());
            throw new PaymentFailedException("the payment page could not be opened, please try again");
        }
        return settings.baseUrl() + "/unifiedcheckout/?publicKey=" + enc(settings.publicKey())
                + "&clientSecret=" + enc(clientSecret);
    }

    /** Request body for POST /v1/intention/. */
    Map<String, Object> intentionBody(Booking b, String reference) {
        long cents = toCents(b.getDepositAmount());
        String description = "Deposit for booking #" + b.getId() + " at " + b.getShop().getName();
        User c = b.getCustomer();
        String[] names = splitName(c.getFullName());

        Map<String, Object> item = new LinkedHashMap<>();
        item.put("name", truncate("Booking #" + b.getId() + " deposit", 50));
        item.put("amount", cents);
        item.put("description", truncate(description, 255));
        item.put("quantity", 1);

        Map<String, Object> billing = new LinkedHashMap<>();
        billing.put("first_name", names[0]);
        billing.put("last_name", names[1]);
        billing.put("email", orNa(c.getEmail()));
        billing.put("phone_number", orNa(c.getPhone()));
        for (String f : List.of("apartment", "floor", "street", "building", "city", "state", "country", "postal_code")) {
            billing.put(f, NA);
        }

        Map<String, Object> customer = new LinkedHashMap<>();
        customer.put("first_name", names[0]);
        customer.put("last_name", names[1]);
        customer.put("email", orNa(c.getEmail()));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("amount", cents);
        body.put("currency", currency);
        body.put("payment_methods", settings.integrationIds());
        body.put("items", List.of(item));
        body.put("billing_data", billing);
        body.put("customer", customer);
        body.put("special_reference", reference);
        body.put("notification_url", settings.publicUrl() + "/api/payments/paymob/webhook");
        body.put("redirection_url", settings.publicUrl() + "/payments/paymob/return?ref=" + enc(reference));
        return body;
    }

    /** Refunds a captured Paymob transaction (the id the webhook gave us). */
    @Override
    public void refund(String reference, BigDecimal amount) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("transaction_id", reference.matches("[0-9]+") ? Long.valueOf(reference) : reference);
        body.put("amount_cents", toCents(amount));
        try {
            http.post().uri("/api/acceptance/void_refund/refund")
                    .header(HttpHeaders.AUTHORIZATION, "Token " + settings.secretKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Paymob refund of {} on transaction {} sent", amount, reference);
        } catch (RestClientException e) {
            log.error("Paymob refund of {} on transaction {} FAILED, refund it by hand in the Paymob dashboard: {}",
                    amount, reference, e.getMessage());
            throw new PaymentFailedException("the refund could not be sent to Paymob");
        }
    }

    public static long toCents(BigDecimal amount) {
        return amount.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact();
    }

    private static String[] splitName(String fullName) {
        String n = fullName == null ? "" : fullName.trim();
        if (n.isEmpty()) return new String[]{NA, NA};
        String[] parts = n.split("\\s+", 2);
        return new String[]{parts[0], parts.length > 1 ? parts[1] : NA};
    }

    private static String orNa(String s) {
        return s == null || s.isBlank() ? NA : s;
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
