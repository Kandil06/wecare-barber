package com.wecare.barber.service;

import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.BookingStatus;
import com.wecare.barber.domain.DepositStatus;
import com.wecare.barber.domain.NotificationType;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Keeps bookings moving when the barber doesn't tap anything. Every 10 minutes:
 * <ul>
 *   <li><b>Expire:</b> a PENDING booking the barber hasn't confirmed within {@code app.bookings.confirm-within}
 *       (default 12 hours) of it being made, or by its start time, whichever comes first, is cancelled. The time
 *       slot is freed and the customer is told to pick another time or shop (BOOKING_EXPIRED). No money is involved:
 *       the booking fee is only asked for after the barber confirms.</li>
 *   <li><b>Complete:</b> a CONFIRMED booking that ended more than {@code app.bookings.auto-complete-after}
 *       (default 3 hours) ago is marked COMPLETED and the customer is asked to rate it. The barber can still mark it
 *       a no-show afterwards (see ShopManagementService.updateBookingStatus).</li>
 * </ul>
 * Each booking is row-locked and re-checked before it changes, so a barber tapping at the same moment wins cleanly.
 * Runs only when scheduling is on (off in the h2 test profile); tests call {@link #runOnce(Instant)}.
 */
@Component
public class BookingLifecycleJob {

    private static final Logger log = LoggerFactory.getLogger(BookingLifecycleJob.class);
    /** Booking times are local to each shop; zones go from UTC-12 to UTC+14. */
    private static final Duration ZONE_SLACK = Duration.ofHours(15);

    private final EntityManager em;
    private final NotificationService notifications;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Duration confirmWithin;
    private final Duration autoCompleteAfter;

    public BookingLifecycleJob(EntityManager em, NotificationService notifications,
                               PlatformTransactionManager txManager, Clock clock,
                               @Value("${app.bookings.confirm-within:PT12H}") Duration confirmWithin,
                               @Value("${app.bookings.auto-complete-after:PT3H}") Duration autoCompleteAfter) {
        this.em = em;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
        this.confirmWithin = confirmWithin;
        this.autoCompleteAfter = autoCompleteAfter;
    }

    public record Result(int expired, int completed) {
    }

    @Scheduled(initialDelayString = "${app.bookings.lifecycle-initial-delay:PT2M}",
            fixedDelayString = "${app.bookings.lifecycle-interval:PT10M}")
    public void run() {
        try {
            Result r = runOnce(Instant.now(clock));
            if (r.expired() > 0 || r.completed() > 0) {
                log.info("Bookings: {} unconfirmed expired, {} auto-completed", r.expired(), r.completed());
            }
        } catch (Exception e) {
            log.warn("Booking lifecycle job failed: {}", e.toString());
        }
    }

    public Result runOnce(Instant now) {
        return new Result(expireUnconfirmed(now), completeFinished(now));
    }

    /** When an unconfirmed booking stops waiting for the barber. */
    public Instant confirmDeadline(Booking b) {
        Instant byAge = b.getCreatedAt().plus(confirmWithin);
        Instant byStart = b.getStartTime().atZone(zone(b.getShop().getTimeZone())).toInstant();
        return byAge.isBefore(byStart) ? byAge : byStart;
    }

    int expireUnconfirmed(Instant now) {
        Integer n = tx.execute(status -> {
            LocalDateTime utcNow = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
            List<Long> ids = em.createQuery("""
                            select b.id from Booking b
                            where b.status = :status and (b.createdAt <= :madeBefore or b.startTime <= :startsBefore)
                            """, Long.class)
                    .setParameter("status", BookingStatus.PENDING)
                    .setParameter("madeBefore", now.minus(confirmWithin))
                    .setParameter("startsBefore", utcNow.plus(ZONE_SLACK))
                    .getResultList();
            int count = 0;
            for (Long id : ids) {
                Booking b = em.find(Booking.class, id, LockModeType.PESSIMISTIC_WRITE);
                if (b == null || b.getStatus() != BookingStatus.PENDING || confirmDeadline(b).isAfter(now)) continue;
                b.setStatus(BookingStatus.CANCELLED);
                if (b.getDepositStatus() != DepositStatus.PAID) { // never paid while pending; be safe anyway
                    b.setDepositStatus(DepositStatus.VOID);
                    b.setCancellationFee(BigDecimal.ZERO);
                }
                notifications.notify(b.getCustomer(), NotificationType.BOOKING_EXPIRED, b, null);
                count++;
            }
            return count;
        });
        return n == null ? 0 : n;
    }

    int completeFinished(Instant now) {
        Integer n = tx.execute(status -> {
            LocalDateTime utcNow = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
            List<Long> ids = em.createQuery("""
                            select b.id from Booking b where b.status = :status and b.endTime <= :endedBefore
                            """, Long.class)
                    .setParameter("status", BookingStatus.CONFIRMED)
                    .setParameter("endedBefore", utcNow.minus(autoCompleteAfter).plus(ZONE_SLACK))
                    .getResultList();
            int count = 0;
            for (Long id : ids) {
                Booking b = em.find(Booking.class, id, LockModeType.PESSIMISTIC_WRITE);
                if (b == null || b.getStatus() != BookingStatus.CONFIRMED) continue;
                Instant end = b.getEndTime().atZone(zone(b.getShop().getTimeZone())).toInstant();
                if (end.plus(autoCompleteAfter).isAfter(now)) continue;
                b.setStatus(BookingStatus.COMPLETED);
                notifications.notify(b.getCustomer(), NotificationType.REVIEW_REQUEST, b, null);
                count++;
            }
            return count;
        });
        return n == null ? 0 : n;
    }

    private static ZoneId zone(String id) {
        try {
            return ZoneId.of(id == null || id.isBlank() ? "UTC" : id);
        } catch (DateTimeException e) {
            return ZoneOffset.UTC;
        }
    }
}
