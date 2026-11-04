package com.wecare.barber.service.payment;

import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.PaymentMethod;
import com.wecare.barber.repo.BookingRepository;
import com.wecare.barber.service.DepositService;
import com.wecare.barber.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Map;

/**
 * Handles Paymob's transaction-processed webhook. Nothing is trusted until the HMAC matches; then only a successful,
 * non-pending, non-refunded/voided transaction for the exact deposit amount marks the deposit paid (once).
 */
@Service
public class PaymobWebhookService {

    private static final Logger log = LoggerFactory.getLogger(PaymobWebhookService.class);

    private final PaymobSettings settings;
    private final BookingRepository bookings;
    private final DepositService deposits;

    public PaymobWebhookService(PaymobSettings settings, BookingRepository bookings, DepositService deposits) {
        this.settings = settings;
        this.bookings = bookings;
        this.deposits = deposits;
    }

    /** @throws ApiException 401 when the HMAC is missing or wrong. */
    @Transactional
    @SuppressWarnings("unchecked")
    public String handle(Map<String, Object> payload, String hmac, String remoteAddr) {
        Object type = payload == null ? null : payload.get("type");
        if ("TOKEN".equals(type)) {
            return "ignored"; // saved-card tokens: we don't store cards
        }
        Map<String, Object> obj = payload != null && payload.get("obj") instanceof Map<?, ?> m
                ? (Map<String, Object>) m : null;
        if (!PaymobHmac.verify(obj, hmac, settings.hmacSecret())) {
            log.warn("Paymob webhook REJECTED: invalid or missing HMAC (from {})", remoteAddr);
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid signature");
        }
        String txId = String.valueOf(obj.get("id"));
        String reference = str(PaymobHmac.value(obj, "order.merchant_order_id"));
        if (reference == null) reference = str(obj.get("special_reference"));
        if (reference == null) reference = str(PaymobHmac.value(obj, "order.special_reference"));

        if (!isTrue(obj.get("success")) || isTrue(obj.get("pending")) || isTrue(obj.get("is_voided"))
                || isTrue(obj.get("is_refunded")) || isTrue(obj.get("error_occured"))) {
            log.info("Paymob transaction {} for {} not successful (success={}, pending={}), nothing to do",
                    txId, reference, obj.get("success"), obj.get("pending"));
            return "not successful";
        }
        Long bookingId = DepositService.bookingIdFromReference(reference);
        Booking b = bookingId == null ? null : bookings.findByIdForUpdate(bookingId).orElse(null);
        if (b == null) {
            log.error("Paymob transaction {} paid with unknown reference {}: check the Paymob dashboard", txId, reference);
            return "unknown booking";
        }
        long cents = obj.get("amount_cents") instanceof Number n ? n.longValue() : -1;
        String outcome = deposits.markPaidByProvider(b, cents, str(obj.get("currency")), txId,
                method(str(PaymobHmac.value(obj, "source_data.type"))));
        log.info("Paymob transaction {} for booking {}: {}", txId, b.getId(), outcome);
        return outcome;
    }

    /** What the return page shows. Read from our database only, never from the redirect's query parameters. */
    public enum ReturnStatus { PAID, PENDING, NOT_FOUND }

    @Transactional(readOnly = true)
    public ReturnStatus returnStatus(String reference) {
        if (reference == null || DepositService.bookingIdFromReference(reference) == null) return ReturnStatus.NOT_FOUND;
        return bookings.findByPaymentCheckoutRef(reference)
                .map(b -> b.getDepositStatus() == com.wecare.barber.domain.DepositStatus.PAID
                        ? ReturnStatus.PAID : ReturnStatus.PENDING)
                .orElse(ReturnStatus.NOT_FOUND);
    }

    private static PaymentMethod method(String sourceType) {
        if (sourceType == null) return null;
        String t = sourceType.toLowerCase(Locale.ROOT);
        if (t.contains("apple")) return PaymentMethod.APPLE_PAY;
        if (t.contains("wallet")) return PaymentMethod.WALLET;
        if (t.contains("card")) return PaymentMethod.VISA;
        return null;
    }

    private static boolean isTrue(Object v) {
        return Boolean.TRUE.equals(v) || "true".equalsIgnoreCase(String.valueOf(v));
    }

    private static String str(Object v) {
        return v == null ? null : String.valueOf(v);
    }
}
