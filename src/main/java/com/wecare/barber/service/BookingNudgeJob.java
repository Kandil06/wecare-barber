package com.wecare.barber.service;

import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.NotificationType;
import com.wecare.barber.domain.Role;
import com.wecare.barber.domain.User;
import com.wecare.barber.push.NudgeMessages;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Once a day (18:00 Cairo time by default): a friendly "time for your next visit" nudge, in-app and as a phone push,
 * to customers who haven't had an appointment for a month. Each customer gets at most one nudge per
 * {@code app.nudges.every} (30 days), and none while they have a booking coming up or had one in that time.
 * Customers who never booked get one a month after signing up. The text rotates (see {@link NudgeMessages}).
 *
 * <p>No email: Brevo's free plan is 300 a day and these are not about a booking. {@code lastNudgeAt} is claimed
 * with a conditional update, so even two servers running the job at once can't nudge anyone twice. At most
 * {@code app.nudges.max-per-run} customers per day, so a big backlog goes out over several days instead of one burst.
 *
 * <p>Off switch: {@code BOOKING_NUDGES_ENABLED=false}. Runs only when scheduling is on (off in the h2 test
 * profile); tests call {@link #sendDueNudges(Instant)} directly.
 */
@Component
public class BookingNudgeJob {

    private static final Logger log = LoggerFactory.getLogger(BookingNudgeJob.class);
    /** Booking times are local to each shop; one day of slack covers every time zone. */
    private static final Duration ZONE_SLACK = Duration.ofDays(1);
    /** The daily run doesn't start at exactly the same instant each day (and databases round times): allow for it. */
    private static final Duration RUN_JITTER = Duration.ofHours(1);

    private final EntityManager em;
    private final NotificationService notifications;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final boolean enabled;
    private final Duration every;
    private final int maxPerRun;

    public BookingNudgeJob(EntityManager em, NotificationService notifications,
                           PlatformTransactionManager txManager, Clock clock,
                           @Value("${app.nudges.enabled:true}") boolean enabled,
                           @Value("${app.nudges.every:P30D}") Duration every,
                           @Value("${app.nudges.max-per-run:300}") int maxPerRun) {
        this.em = em;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(txManager);
        this.clock = clock;
        this.enabled = enabled;
        this.every = every;
        this.maxPerRun = maxPerRun;
    }

    @Scheduled(cron = "${app.nudges.cron:0 0 18 * * *}", zone = "${app.region.time-zone:Africa/Cairo}")
    public void run() {
        if (!enabled) return;
        try {
            int sent = sendDueNudges(Instant.now(clock));
            if (sent > 0) log.info("Sent {} monthly booking nudge(s)", sent);
        } catch (Exception e) {
            log.warn("Booking nudge job failed: {}", e.toString());
        }
    }

    /** Nudges the customers who are due at {@code now}; returns how many were nudged. */
    public int sendDueNudges(Instant now) {
        Instant cutoff = now.minus(every);
        Instant lastNudgeBy = cutoff.plus(RUN_JITTER);
        // Any booking starting after this (past, upcoming, even cancelled) means the customer is active: skip them.
        LocalDateTime recent = LocalDateTime.ofInstant(cutoff, ZoneOffset.UTC).minus(ZONE_SLACK);
        Integer sent = tx.execute(status -> {
            List<User> due = em.createQuery("""
                            select u from User u
                            where u.role = :role and u.deletedAt is null and u.bannedAt is null
                              and u.createdAt <= :cutoff
                              and (u.lastNudgeAt is null or u.lastNudgeAt <= :lastNudgeBy)
                              and not exists (select b.id from Booking b where b.customer = u and b.startTime > :recent)
                            order by u.id
                            """, User.class)
                    .setParameter("role", Role.CUSTOMER)
                    .setParameter("cutoff", cutoff)
                    .setParameter("recent", recent)
                    .setParameter("lastNudgeBy", lastNudgeBy)
                    .setMaxResults(maxPerRun)
                    .getResultList();
            int count = 0;
            for (User u : due) {
                int claimed = em.createQuery("""
                                update User u set u.lastNudgeAt = :now, u.nudgesSent = coalesce(u.nudgesSent, 0) + 1
                                where u.id = :id and (u.lastNudgeAt is null or u.lastNudgeAt <= :lastNudgeBy)
                                """)
                        .setParameter("now", now).setParameter("lastNudgeBy", lastNudgeBy).setParameter("id", u.getId())
                        .executeUpdate();
                if (claimed != 1) continue;
                Booking last = lastBooking(u);
                // Start each customer at a different message, then move one along with every nudge.
                NudgeMessages.Message m = NudgeMessages.pick(last != null, u.getId() + u.getNudgesSent());
                notifications.notifyWithNote(u, NotificationType.BOOKING_NUDGE, last, m.key());
                count++;
            }
            return count;
        });
        return sent == null ? 0 : sent;
    }

    private Booking lastBooking(User u) {
        List<Booking> last = em.createQuery("""
                        select b from Booking b join fetch b.shop
                        where b.customer = :u order by b.startTime desc
                        """, Booking.class)
                .setParameter("u", u).setMaxResults(1).getResultList();
        return last.isEmpty() ? null : last.get(0);
    }
}
