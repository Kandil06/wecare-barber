package com.wecare.barber.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Deposit and return policy: see {@link #deposit} for the amount. The deposit is refunded only when the booking is cancelled at least
 * {@code freeCancellationHours} before it starts. Later cancellations and no-shows get no money back.
 */
@Component
public class BookingPolicy {

    private final int freeCancellationHours;
    private final int depositPercent;
    private final BigDecimal depositMin;
    private final BigDecimal depositMax;
    private final BigDecimal depositFromTotal;

    /** Default rule: 20% of the total, at least 20 EGP and at most 75 EGP, for totals from 60 EGP up. */
    public BookingPolicy(int freeCancellationHours, int depositPercent) {
        this(freeCancellationHours, depositPercent, new BigDecimal("20"), new BigDecimal("75"), new BigDecimal("60"));
    }

    @org.springframework.beans.factory.annotation.Autowired
    public BookingPolicy(@Value("${app.booking.free-cancellation-hours:3}") int freeCancellationHours,
                         @Value("${app.booking.deposit-percent:20}") int depositPercent,
                         @Value("${app.booking.deposit-min:20}") BigDecimal depositMin,
                         @Value("${app.booking.deposit-max:75}") BigDecimal depositMax,
                         @Value("${app.booking.deposit-from-total:60}") BigDecimal depositFromTotal) {
        if (depositMin.compareTo(depositMax) > 0) {
            throw new IllegalArgumentException("app.booking.deposit-min must not be above deposit-max");
        }
        this.freeCancellationHours = freeCancellationHours;
        this.depositPercent = depositPercent;
        this.depositMin = depositMin;
        this.depositMax = depositMax;
        this.depositFromTotal = depositFromTotal;
    }

    public BigDecimal depositMin() {
        return depositMin;
    }

    public BigDecimal depositMax() {
        return depositMax;
    }

    public BigDecimal depositFromTotal() {
        return depositFromTotal;
    }

    public int freeCancellationHours() {
        return freeCancellationHours;
    }

    public int depositPercent() {
        return depositPercent;
    }

    /**
     * {@code depositPercent}% of the total, kept between {@code depositMin} and {@code depositMax} EGP.
     * Bookings under {@code depositFromTotal} EGP have no deposit (paid in full at the shop).
     * With the defaults: 60 EGP pays 20, 200 pays 40, 375 and above pay 75 (also a 10,000 EGP booking).
     */
    public BigDecimal deposit(BigDecimal total) {
        if (total == null || total.compareTo(depositFromTotal) < 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        BigDecimal pct = total.multiply(BigDecimal.valueOf(depositPercent)).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        return pct.max(depositMin).min(depositMax).min(total).setScale(2, RoundingMode.HALF_UP);
    }

    /** Both times are in the shop's local time. */
    public boolean refundable(LocalDateTime now, LocalDateTime bookingStart) {
        return !Duration.between(now, bookingStart).minusHours(freeCancellationHours).isNegative();
    }
}
