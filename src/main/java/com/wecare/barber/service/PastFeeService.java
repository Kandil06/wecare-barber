package com.wecare.barber.service;

import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.DepositStatus;
import com.wecare.barber.domain.NotificationType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Closes a booking that is cancelled or a no-show. The app takes no payments: customers deal with the barber directly.
 * Bookings made while We Care still charged an online booking fee may have one that was PAID. The app can't send that
 * money back, so a fee that must be refunded stays PAID on the cancelled booking (an admin refunds it by hand; see
 * Admin > Reports > Past payments) and is never shown as refunded.
 */
@Service
@Transactional
public class PastFeeService {

    private static final Logger log = LoggerFactory.getLogger(PastFeeService.class);

    private final BookingPolicy policy;
    private final NotificationService notifications;
    private final Clock clock;

    public PastFeeService(BookingPolicy policy, NotificationService notifications, Clock clock) {
        this.policy = policy;
        this.notifications = notifications;
        this.clock = clock;
    }

    public void onCustomerCancel(Booking b) {
        LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneId.of(b.getShop().getTimeZone())));
        settle(b, policy.refundable(now, b.getStartTime()));
    }

    public void onShopCancel(Booking b) {
        boolean refundOwed = settle(b, true);
        notifications.notify(b.getCustomer(), NotificationType.BOOKING_CANCELLED_BY_SHOP, b,
                refundOwed ? b.getDepositAmount() : null);
    }

    public void onNoShow(Booking b) {
        settle(b, false);
    }

    /** Returns true when an old paid fee must be refunded by hand. */
    private boolean settle(Booking b, boolean refund) {
        if (b.getDepositStatus() != DepositStatus.PAID) {
            b.setDepositStatus(DepositStatus.VOID);
            b.setCancellationFee(BigDecimal.ZERO);
            return false;
        }
        if (refund) {
            b.setCancellationFee(BigDecimal.ZERO);
            log.warn("Booking {} was cancelled: refund its old booking fee by hand", b.getId());
            return true;
        }
        b.setDepositStatus(DepositStatus.FORFEITED);
        b.setCancellationFee(b.getDepositAmount());
        return false;
    }
}
