package com.wecare.barber.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Booking fee and return policy. The booking fee (stored as the booking's "deposit") is paid online after the barber
 * confirms, ON TOP of the service price: the barber still gets the full price at the shop, and We Care keeps the fee.
 * See {@link #deposit} for the amount. The fee is refunded only when the booking is cancelled at least
 * {@code freeCancellationHours} before it starts. Later cancellations and no-shows get no money back.
 */
@Component
public class BookingPolicy {

    private final int freeCancellationHours;
    private final BigDecimal feePercent;
    private final BigDecimal feeBase;
    private final BigDecimal feeDecay;

    /** Default curve: 10% of the price plus 20 x e^(-price / 200). */
    public BookingPolicy(int freeCancellationHours) {
        this(freeCancellationHours, new BigDecimal("10"), new BigDecimal("20"), new BigDecimal("200"));
    }

    @org.springframework.beans.factory.annotation.Autowired
    public BookingPolicy(@Value("${app.booking.free-cancellation-hours:3}") int freeCancellationHours,
                         @Value("${app.booking.fee-percent:10}") BigDecimal feePercent,
                         @Value("${app.booking.fee-base:20}") BigDecimal feeBase,
                         @Value("${app.booking.fee-decay:200}") BigDecimal feeDecay) {
        if (feeDecay.signum() <= 0) {
            throw new IllegalArgumentException("app.booking.fee-decay must be above 0");
        }
        this.freeCancellationHours = freeCancellationHours;
        this.feePercent = feePercent;
        this.feeBase = feeBase;
        this.feeDecay = feeDecay;
    }

    public int freeCancellationHours() {
        return freeCancellationHours;
    }

    /** The share of the price the fee settles at on big bookings (10). */
    public BigDecimal feePercent() {
        return feePercent;
    }

    /** The fee on the smallest bookings (20 EGP). */
    public BigDecimal feeBase() {
        return feeBase;
    }

    /**
     * Booking fee in whole EGP: {@code feePercent}% of the price + {@code feeBase} x e^(-price / feeDecay).
     * Small bookings pay about {@code feeBase}; the fixed part fades as the price grows, so big bookings pay
     * about {@code feePercent}%. With the defaults (10%, 20, 200) it never drops below 20 EGP:
     * 60 -> 21, 100 -> 22, 150 -> 24, 200 -> 27, 300 -> 34, 500 -> 52, 1,000 -> 100, 10,000 -> 1,000.
     */
    public BigDecimal deposit(BigDecimal total) {
        if (total == null || total.signum() <= 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        double price = total.doubleValue();
        double fee = price * feePercent.doubleValue() / 100.0
                + feeBase.doubleValue() * Math.exp(-price / feeDecay.doubleValue());
        return BigDecimal.valueOf(fee).setScale(0, RoundingMode.HALF_UP).setScale(2);
    }

    /** Both times are in the shop's local time. */
    public boolean refundable(LocalDateTime now, LocalDateTime bookingStart) {
        return !Duration.between(now, bookingStart).minusHours(freeCancellationHours).isNegative();
    }
}
