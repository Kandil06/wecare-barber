package com.wecare.barber.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class BookingPolicyTest {

    private final BookingPolicy policy = new BookingPolicy(3, 20);
    private final LocalDateTime start = LocalDateTime.of(2026, 11, 1, 18, 0);

    @Test
    void depositIsRefundableOnlyThreeOrMoreHoursBeforeTheBooking() {
        assertThat(policy.refundable(start.minusHours(5), start)).isTrue();
        assertThat(policy.refundable(start.minusHours(3), start)).isTrue();
        assertThat(policy.refundable(start.minusHours(3).plusMinutes(1), start)).isFalse();
        assertThat(policy.refundable(start.minusMinutes(30), start)).isFalse();
        assertThat(policy.refundable(start.plusMinutes(10), start)).isFalse();
    }

    @Test
    void depositIsAPercentageOfTheTotal() {
        assertThat(policy.deposit(new BigDecimal("650"))).isEqualByComparingTo("130.00");
        assertThat(policy.deposit(new BigDecimal("99.99"))).isEqualByComparingTo("20.00");
    }
}
