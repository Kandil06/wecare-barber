package com.wecare.barber.service;

import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.BookingStatus;
import com.wecare.barber.domain.NotificationType;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Every 10 minutes: tells customers that a CONFIRMED appointment starts within the next 2 hours (in-app and,
 * when configured, as a phone push). Each booking gets one reminder: {@code reminderSentAt} is claimed with a
 * conditional update, so even two servers running the job at once can't send it twice.
 *
 * <p>Runs only when scheduling is on ({@code app.scheduling.enabled}, off in the h2 test profile); tests call
 * {@link #sendDueReminders(Instant)} directly.
 */
@Component
public class BookingReminderJob {

    private static final Logger log = LoggerFactory.getLogger(BookingReminderJob.class);
    /** Booking times are local to each shop; zones go from UTC-12 to UTC+14, so look this far either side of UTC. */
    private static final Duration ZONE_SLACK = Duration.ofHours(15);

    private final EntityManager em;
    private final NotificationService notifications;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Duration lead;

    public BookingReminderJob(EntityManager em, NotificationService notifications,
                              PlatformTransactionManager txManager, Clock clock,
                              @Value("${app.reminders.lead:PT2H}") Duration lead) {
        this.em = em;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
        this.lead = lead;
    }

    @Scheduled(initialDelayString = "${app.reminders.initial-delay:PT1M}", fixedDelayString = "${app.reminders.interval:PT10M}")
    public void run() {
        try {
            int sent = sendDueReminders(Instant.now(clock));
            if (sent > 0) log.info("Sent {} booking reminder(s)", sent);
        } catch (Exception e) {
            log.warn("Booking reminder job failed: {}", e.toString());
        }
    }

    /** Sends the reminders that are due at {@code now}; returns how many were sent. */
    public int sendDueReminders(Instant now) {
        Integer sent = tx.execute(status -> {
            LocalDateTime utcNow = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
            List<Booking> candidates = em.createQuery("""
                            select b from Booking b join fetch b.shop join fetch b.customer
                            where b.status = :status and b.reminderSentAt is null
                              and b.startTime > :from and b.startTime <= :to
                            """, Booking.class)
                    .setParameter("status", BookingStatus.CONFIRMED)
                    .setParameter("from", utcNow.minus(ZONE_SLACK))
                    .setParameter("to", utcNow.plus(lead).plus(ZONE_SLACK))
                    .getResultList();
            int count = 0;
            for (Booking b : candidates) {
                Instant start = b.getStartTime().atZone(zone(b.getShop().getTimeZone())).toInstant();
                if (!start.isAfter(now) || start.isAfter(now.plus(lead))) continue;
                int claimed = em.createQuery("update Booking b set b.reminderSentAt = :now where b.id = :id and b.reminderSentAt is null")
                        .setParameter("now", now).setParameter("id", b.getId()).executeUpdate();
                if (claimed == 1) {
                    notifications.notify(b.getCustomer(), NotificationType.BOOKING_REMINDER, b, null);
                    count++;
                }
            }
            return count;
        });
        return sent == null ? 0 : sent;
    }

    private static ZoneId zone(String id) {
        try {
            return ZoneId.of(id == null || id.isBlank() ? "UTC" : id);
        } catch (DateTimeException e) {
            return ZoneOffset.UTC;
        }
    }
}
