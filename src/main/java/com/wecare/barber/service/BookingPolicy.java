package com.wecare.barber.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Deposit and return policy: the deposit is refunded only when the booking is cancelled at least
 * {@code freeCancellationHours} before it starts. Later cancellations and no-shows get no money back.
 */
@Component
public class BookingPolicy {

    private final int freeCancellationHours;
    private final int depositPercent;

    public BookingPolicy(@Value("${app.booking.free-cancellation-hours:3}") int freeCancellationHours,
                         @Value("${app.booking.deposit-percent:20}") int depositPercent) {
        this.freeCancellationHours = freeCancellationHours;
        this.depositPercent = depositPercent;
    }

    public int freeCancellationHours() {
        return freeCancellationHours;
    }

    public int depositPercent() {
        return depositPercent;
    }

    public BigDecimal deposit(BigDecimal total) {
        return total.multiply(BigDecimal.valueOf(depositPercent)).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    /** Both times are in the shop's local time. */
    public boolean refundable(LocalDateTime now, LocalDateTime bookingStart) {
        return !Duration.between(now, bookingStart).minusHours(freeCancellationHours).isNegative();
    }
}
