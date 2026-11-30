package com.wecare.barber.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;

/** Cancellation policy: cancel at least {@code freeCancellationHours} before the booking starts. */
@Component
public class BookingPolicy {

    private final int freeCancellationHours;

    public BookingPolicy(@Value("${app.booking.free-cancellation-hours:3}") int freeCancellationHours) {
        this.freeCancellationHours = freeCancellationHours;
    }

    public int freeCancellationHours() {
        return freeCancellationHours;
    }

    /** Both times are in the shop's local time. */
    public boolean refundable(LocalDateTime now, LocalDateTime bookingStart) {
        return !Duration.between(now, bookingStart).minusHours(freeCancellationHours).isNegative();
    }
}
