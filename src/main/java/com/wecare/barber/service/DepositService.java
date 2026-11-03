package com.wecare.barber.service;

import com.wecare.barber.domain.*;
import com.wecare.barber.service.payment.PaymentGateway;
import com.wecare.barber.service.payment.PaymentGateway.PaymentFailedException;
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

    public void pay(Booking b, PaymentMethod method) {
        if (b.getStatus() != BookingStatus.CONFIRMED || b.getDepositStatus() != DepositStatus.DUE) {
            throw ApiException.badRequest(b.getDepositStatus() == DepositStatus.PAID
                    ? "Deposit already paid" : "The deposit can be paid once the barber confirms the booking");
        }
        PaymentGateway pg = gateway.getIfAvailable();
        if (pg == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Online payment is not available yet");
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
