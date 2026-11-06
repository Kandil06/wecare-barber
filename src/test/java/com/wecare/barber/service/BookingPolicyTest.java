package com.wecare.barber.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class BookingPolicyTest {

    private final BookingPolicy policy = new BookingPolicy(3);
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
    void feeStartsAtTwentyAndSettlesAtTenPercent() {
        assertThat(policy.deposit(BigDecimal.ZERO)).isEqualByComparingTo("0");
        assertThat(policy.deposit(new BigDecimal("1"))).isEqualByComparingTo("20.00");
        assertThat(policy.deposit(new BigDecimal("60"))).isEqualByComparingTo("21.00");
        assertThat(policy.deposit(new BigDecimal("100"))).isEqualByComparingTo("22.00");
        assertThat(policy.deposit(new BigDecimal("150"))).isEqualByComparingTo("24.00");
        assertThat(policy.deposit(new BigDecimal("200"))).isEqualByComparingTo("27.00");
        assertThat(policy.deposit(new BigDecimal("300"))).isEqualByComparingTo("34.00");
        assertThat(policy.deposit(new BigDecimal("500"))).isEqualByComparingTo("52.00");
        assertThat(policy.deposit(new BigDecimal("1000"))).isEqualByComparingTo("100.00");
        assertThat(policy.deposit(new BigDecimal("10000"))).isEqualByComparingTo("1000.00");
    }

    @Test
    void feeNeverDropsBelowTwentyEgp() {
        for (int price = 1; price <= 2000; price++) {
            assertThat(policy.deposit(BigDecimal.valueOf(price))).isGreaterThanOrEqualTo(new BigDecimal("20"));
        }
    }

    @Test
    void feeCurveIsConfigurable() {
        var custom = new BookingPolicy(3, new BigDecimal("5"), new BigDecimal("30"), new BigDecimal("100"));
        assertThat(custom.deposit(new BigDecimal("1"))).isEqualByComparingTo("30.00");
        assertThat(custom.deposit(new BigDecimal("5000"))).isEqualByComparingTo("250.00");
    }
}
