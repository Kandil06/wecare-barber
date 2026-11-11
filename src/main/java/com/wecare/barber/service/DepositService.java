package com.wecare.barber.service;

import com.wecare.barber.domain.*;
import com.wecare.barber.service.payment.CheckoutPaymentGateway;
import com.wecare.barber.service.payment.PaymentGateway;
import com.wecare.barber.service.payment.PaymentGateway.PaymentFailedException;
import com.wecare.barber.service.payment.PaymentLinkGateway;
import com.wecare.barber.web.ApiException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Deposit lifecycle. The barber confirms -> the customer is notified to pay -> on cancellation the
 * deposit is refunded only if the customer cancels at least {@link BookingPolicy#freeCancellationHours()}
 * before the start, or the shop cancels.
 */
@Service
@Transactional
public class DepositService {

    private final BookingPolicy policy;
    private final NotificationService notifications;
    private final ObjectProvider<PaymentGateway> gateway;
    private final Clock clock;
    private final String currency;

    public DepositService(BookingPolicy policy, NotificationService notifications,
                          ObjectProvider<PaymentGateway> gateway, Clock clock,
                          @Value("${app.region.currency:EGP}") String currency) {
        this.policy = policy;
        this.notifications = notifications;
        this.gateway = gateway;
        this.clock = clock;
        this.currency = currency;
    }

    /** False until a payment provider is configured: bookings then have no deposit and are paid at the shop. */
    public boolean enabled() {
        return gateway.getIfAvailable() != null;
    }

    /** Barber confirmed the booking: ask the customer to pay. */
    public void requestDeposit(Booking b) {
        if (b.getDepositAmount().signum() <= 0 || b.getDepositStatus() != DepositStatus.NOT_DUE) {
            return;
        }
        b.setDepositStatus(DepositStatus.DUE);
        notifications.notify(b.getCustomer(), NotificationType.DEPOSIT_DUE, b, b.getDepositAmount());
    }

    /**
     * Pays the deposit. Providers that charge directly mark it paid at once and this returns null; hosted-checkout
     * providers (Paymob) return the page to send the customer to, and the deposit stays DUE until their webhook.
     */
    public String pay(Booking b, PaymentMethod method) {
        if (b.getStatus() != BookingStatus.CONFIRMED || b.getDepositStatus() != DepositStatus.DUE) {
            throw ApiException.badRequest(b.getDepositStatus() == DepositStatus.PAID
                    ? "Deposit already paid" : "The deposit can be paid once the barber confirms the booking");
        }
        PaymentGateway pg = gateway.getIfAvailable();
        if (pg == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Online payment is not available yet");
        }
        if (method == null && !(pg instanceof PaymentLinkGateway)) {
            throw ApiException.badRequest("method is required");
        }
        if (pg instanceof CheckoutPaymentGateway checkout) {
            String reference = checkoutReference(b);
            String url;
            try {
                url = checkout.startCheckout(b, method, reference);
            } catch (PaymentFailedException e) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "Payment could not start: " + e.getMessage());
            }
            b.setPaymentCheckoutRef(reference);
            b.setPaymentMethod(method);
            return url;
        }
        String ref;
        try {
            ref = pg.charge(method, b.getDepositAmount(), currency, "Deposit for booking #" + b.getId());
        } catch (PaymentFailedException e) {
            throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "Payment declined: " + e.getMessage());
        }
        b.setPaymentMethod(method);
        b.setPaymentReference(ref);
        b.setDepositPaidAt(Instant.now(clock));
        b.setDepositStatus(DepositStatus.PAID);
        return null;
    }

    /** "WC-{bookingId}-{random}": unique per attempt (Paymob refuses a reused one) and unguessable. */
    static String checkoutReference(Booking b) {
        byte[] random = new byte[12];
        RANDOM.nextBytes(random);
        return "WC-" + b.getId() + "-" + java.util.HexFormat.of().formatHex(random);
    }

    /** The booking id inside a reference made by {@link #checkoutReference}, or null. */
    public static Long bookingIdFromReference(String reference) {
        if (reference == null) return null;
        var m = java.util.regex.Pattern.compile("^WC-(\\d{1,18})-[0-9a-f]{24}$").matcher(reference);
        return m.matches() ? Long.valueOf(m.group(1)) : null;
    }

    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    /**
     * Paymob's signed webhook says the customer paid. Marks the deposit paid once; a repeat of the same webhook
     * changes nothing. Returns what happened, for the log.
     */
    public String markPaidByProvider(Booking b, long amountCents, String paidCurrency, String transactionId,
                                     PaymentMethod method) {
        if (b.getDepositStatus() == DepositStatus.PAID) {
            return transactionId.equals(b.getPaymentReference()) ? "already paid (repeat webhook)"
                    : "already paid by transaction " + b.getPaymentReference() + ", new one " + transactionId + " needs a manual refund";
        }
        long expected = com.wecare.barber.service.payment.PaymobGateway.toCents(b.getDepositAmount());
        if (amountCents != expected || !currency.equalsIgnoreCase(paidCurrency)) {
            return "amount mismatch: got " + amountCents + " " + paidCurrency + ", expected " + expected + " " + currency
                    + " (not marked paid)";
        }
        if (b.getStatus() != BookingStatus.CONFIRMED || b.getDepositStatus() != DepositStatus.DUE) {
            // Paid on a booking that was cancelled meanwhile: give the money back.
            try {
                gateway.getObject().refund(transactionId, b.getDepositAmount());
                return "booking is " + b.getStatus() + "/" + b.getDepositStatus() + ", payment refunded";
            } catch (RuntimeException e) {
                return "booking is " + b.getStatus() + "/" + b.getDepositStatus()
                        + ", automatic refund failed, refund transaction " + transactionId + " by hand";
            }
        }
        if (method != null) b.setPaymentMethod(method);
        b.setPaymentReference(transactionId);
        b.setDepositPaidAt(Instant.now(clock));
        b.setDepositStatus(DepositStatus.PAID);
        return "deposit marked paid";
    }

    /**
     * Payment-link provider: an admin saw the payment in the provider's dashboard and marks the deposit paid.
     * {@code reference} is the provider's transaction id, kept for reconciliation.
     */
    public void markPaidByAdmin(Booking b, String reference) {
        if (b.getDepositStatus() == DepositStatus.PAID) {
            throw ApiException.badRequest("Deposit already paid");
        }
        if (b.getStatus() != BookingStatus.CONFIRMED || b.getDepositStatus() != DepositStatus.DUE) {
            throw ApiException.badRequest("Only a confirmed booking with a fee due can be marked paid");
        }
        b.setPaymentReference(reference == null || reference.isBlank() ? "MANUAL" : reference.trim());
        b.setDepositPaidAt(Instant.now(clock));
        b.setDepositStatus(DepositStatus.PAID);
    }

    /** The customer cancels: money back only when early enough. */
    public void onCustomerCancel(Booking b) {
        LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneId.of(b.getShop().getTimeZone())));
        settle(b, policy.refundable(now, b.getStartTime()));
    }

    /** The shop cancels: the customer always gets the deposit back. */
    public void onShopCancel(Booking b) {
        settle(b, true);
        notifications.notify(b.getCustomer(), NotificationType.BOOKING_CANCELLED_BY_SHOP, b,
                b.getDepositStatus() == DepositStatus.REFUNDED ? b.getDepositAmount() : null);
    }

    public void onNoShow(Booking b) {
        settle(b, false);
    }

    private void settle(Booking b, boolean refund) {
        if (b.getDepositStatus() != DepositStatus.PAID) {
            b.setDepositStatus(DepositStatus.VOID);
            b.setCancellationFee(BigDecimal.ZERO);
            return;
        }
        if (refund) {
            gateway.getObject().refund(b.getPaymentReference(), b.getDepositAmount());
            b.setDepositStatus(DepositStatus.REFUNDED);
            b.setCancellationFee(BigDecimal.ZERO);
        } else {
            b.setDepositStatus(DepositStatus.FORFEITED);
            b.setCancellationFee(b.getDepositAmount());
        }
    }
}
