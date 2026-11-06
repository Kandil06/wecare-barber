package com.wecare.barber.service;

import com.wecare.barber.domain.NotificationType;
import com.wecare.barber.domain.User;
import com.wecare.barber.push.PushEvent;
import com.wecare.barber.push.PushMessages;
import com.wecare.barber.repo.UserRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Emails the booking notifications that matter most (confirmed, reminder, new booking for the barber, cancelled by
 * the shop), in Arabic and English, using the same texts as the phone push. Sent after the transaction commits, on
 * a background thread, and best effort: a mail error is only logged, because the in-app inbox and push already have
 * the notification. Off when MAIL_HOST is empty, or with BOOKING_EMAILS_ENABLED=false.
 */
@Component
public class BookingEmailer {

    private static final Logger log = LoggerFactory.getLogger(BookingEmailer.class);

    static final Set<NotificationType> EMAILED = Set.of(
            NotificationType.BOOKING_CONFIRMED, NotificationType.DEPOSIT_DUE, NotificationType.BOOKING_REMINDER,
            NotificationType.NEW_BOOKING, NotificationType.BOOKING_CANCELLED_BY_SHOP, NotificationType.BOOKING_EXPIRED);

    private final ObjectProvider<JavaMailSender> sender;
    private final UserRepository users;
    private final PushMessages messages;
    private final String from;
    private final boolean enabled;
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 60, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1000), r -> {
        Thread t = new Thread(r, "booking-mail");
        t.setDaemon(true);
        return t;
    });

    public BookingEmailer(ObjectProvider<JavaMailSender> sender, UserRepository users, PushMessages messages,
                          @Value("${spring.mail.host:}") String host,
                          @Value("${app.two-factor.mail-from}") String from,
                          @Value("${app.booking-emails.enabled:true}") boolean enabled) {
        this.sender = sender;
        this.users = users;
        this.messages = messages;
        this.from = from;
        this.enabled = enabled && host != null && !host.isBlank();
        executor.allowCoreThreadTimeOut(true);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onNotification(PushEvent event) {
        if (!enabled || !EMAILED.contains(event.type())) return;
        try {
            executor.execute(() -> deliver(event));
        } catch (RejectedExecutionException e) {
            log.warn("Booking email queue full, skipped a {} email to user {}", event.type(), event.recipientId());
        }
    }

    /** Package-private so tests can call it directly. */
    void deliver(PushEvent event) {
        try {
            User user = users.findById(event.recipientId()).orElse(null);
            if (user == null || user.isDeleted() || user.isBanned() || user.getEmail() == null) return;
            SimpleMailMessage msg = message(user.getEmail(), event);
            sender.getObject().send(msg);
        } catch (Exception e) {
            log.warn("Could not email the {} notification to user {}: {}", event.type(), event.recipientId(), e.toString());
        }
    }

    SimpleMailMessage message(String to, PushEvent event) {
        PushMessages.Text ar = messages.build(event, "ar");
        PushMessages.Text en = messages.build(event, "en");
        SimpleMailMessage msg = new SimpleMailMessage();
        msg.setFrom(from);
        msg.setTo(to);
        msg.setSubject(ar.title() + " | " + en.title() + " - We Care");
        msg.setText(ar.body() + "\n\n" + en.body() + "\n\nhttps://wecareworkshop.com\n");
        return msg;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }
}
