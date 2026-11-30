package com.wecare.barber.service;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class BookingPolicyTest {

    private final BookingPolicy policy = new BookingPolicy(3);
    private final LocalDateTime start = LocalDateTime.of(2026, 11, 1, 18, 0);

    @Test
    void cancellationIsFreeOnlyThreeOrMoreHoursBeforeTheBooking() {
        assertThat(policy.refundable(start.minusHours(5), start)).isTrue();
        assertThat(policy.refundable(start.minusHours(3), start)).isTrue();
        assertThat(policy.refundable(start.minusHours(3).plusMinutes(1), start)).isFalse();
        assertThat(policy.refundable(start.minusMinutes(30), start)).isFalse();
        assertThat(policy.refundable(start.plusMinutes(10), start)).isFalse();
    }
}
