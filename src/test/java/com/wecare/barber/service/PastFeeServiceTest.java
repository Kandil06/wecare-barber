package com.wecare.barber.service;

import com.wecare.barber.domain.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** Old bookings whose fee was PAID before payments were removed can still be closed, with no payment provider. */
class PastFeeServiceTest {

    private final NotificationService notifications = mock(NotificationService.class);
    private final PastFeeService fees = new PastFeeService(new BookingPolicy(3), notifications,
            Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC));
    private Booking b;

    @BeforeEach
    void paidBooking() {
        User user = new User("a@test.com", "x", "A", null, Role.CUSTOMER);
        Shop shop = new Shop(user, "Shop");
        shop.setTimeZone("UTC");
        b = new Booking(shop, user);
        b.setStartTime(LocalDateTime.of(2026, 12, 1, 18, 0));
        b.setDepositAmount(new BigDecimal("27.00"));
        b.setDepositStatus(DepositStatus.PAID);
    }

    @Test
    void refundOwed_staysPaidUntilSomeoneRefundsIt() {
        fees.onCustomerCancel(b);
        assertThat(b.getDepositStatus()).isEqualTo(DepositStatus.PAID);
        assertThat(b.getCancellationFee()).isZero();
    }

    @Test
    void shopCancel_tellsTheCustomerTheRefundAmount() {
        fees.onShopCancel(b);
        assertThat(b.getDepositStatus()).isEqualTo(DepositStatus.PAID);
        verify(notifications).notify(eq(b.getCustomer()), eq(NotificationType.BOOKING_CANCELLED_BY_SHOP), eq(b),
                eq(new BigDecimal("27.00")));
    }

    @Test
    void lateCancelOrNoShow_isNotRefunded() {
        b.setStartTime(LocalDateTime.of(2026, 12, 1, 11, 0));
        fees.onCustomerCancel(b);
        assertThat(b.getDepositStatus()).isEqualTo(DepositStatus.FORFEITED);
        assertThat(b.getCancellationFee()).isEqualByComparingTo("27");
    }

    @Test
    void unpaidFee_isDropped() {
        b.setDepositStatus(DepositStatus.DUE);
        fees.onNoShow(b);
        assertThat(b.getDepositStatus()).isEqualTo(DepositStatus.VOID);
    }
}
