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
    void depositIsTwentyPercentBetweenTwentyAndSeventyFiveEgp() {
        assertThat(policy.deposit(new BigDecimal("59.99"))).isEqualByComparingTo("0");
        assertThat(policy.deposit(new BigDecimal("60"))).isEqualByComparingTo("20.00");
        assertThat(policy.deposit(new BigDecimal("99.99"))).isEqualByComparingTo("20.00");
        assertThat(policy.deposit(new BigDecimal("200"))).isEqualByComparingTo("40.00");
        assertThat(policy.deposit(new BigDecimal("375"))).isEqualByComparingTo("75.00");
        assertThat(policy.deposit(new BigDecimal("650"))).isEqualByComparingTo("75.00");
        assertThat(policy.deposit(new BigDecimal("10000"))).isEqualByComparingTo("75.00");
    }

    @Test
    void depositLimitsAreConfigurable() {
        var custom = new BookingPolicy(3, 10, new BigDecimal("30"), new BigDecimal("100"), BigDecimal.ZERO);
        assertThat(custom.deposit(new BigDecimal("50"))).isEqualByComparingTo("30.00");
        assertThat(custom.deposit(new BigDecimal("5000"))).isEqualByComparingTo("100.00");
    }
}
