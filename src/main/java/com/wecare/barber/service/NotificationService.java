package com.wecare.barber.service;

import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.Notification;
import com.wecare.barber.domain.NotificationType;
import com.wecare.barber.domain.User;
import com.wecare.barber.dto.Dtos.NotificationResponse;
import com.wecare.barber.push.PushEvent;
import com.wecare.barber.repo.NotificationRepository;
import com.wecare.barber.security.AuthUser;
import com.wecare.barber.web.ApiException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * In-app inbox. The apps poll {@code /api/notifications/unread-count}. Every notification is also sent as a phone
 * push (Firebase Cloud Messaging) after the transaction commits, when push is configured; see
 * {@link com.wecare.barber.push.PushDispatcher}.
 */
@Service
@Transactional
public class NotificationService {

    private final NotificationRepository notifications;
    private final ApplicationEventPublisher events;

    public NotificationService(NotificationRepository notifications, ApplicationEventPublisher events) {
        this.notifications = notifications;
        this.events = events;
    }

    public void notify(User recipient, NotificationType type, Booking booking, BigDecimal amount) {
        notifications.save(new Notification(recipient, type, booking, amount));
        // Shop name and time are read now, while the Hibernate session is open; the push goes after commit.
        events.publishEvent(new PushEvent(recipient.getId(), type, booking == null ? null : booking.getId(),
                booking == null ? null : booking.getShop().getName(), booking == null ? null : booking.getStartTime(),
                amount, null));
    }

    /** A notification about a booking that also carries a note (the monthly nudge: last booking + message variant). */
    public void notifyWithNote(User recipient, NotificationType type, Booking booking, String note) {
        notifications.save(new Notification(recipient, type, booking, note));
        events.publishEvent(new PushEvent(recipient.getId(), type, booking == null ? null : booking.getId(),
                booking == null ? null : booking.getShop().getName(), booking == null ? null : booking.getStartTime(),
                null, note));
    }

    public void notify(User recipient, NotificationType type, String note) {
        notifications.save(new Notification(recipient, type, note));
        events.publishEvent(new PushEvent(recipient.getId(), type, null, null, null, null, note));
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> mine(AuthUser caller) {
        return notifications.findByRecipientIdOrderByCreatedAtDesc(caller.id(), PageRequest.of(0, 50)).stream()
                .map(NotificationResponse::of).toList();
    }

    @Transactional(readOnly = true)
    public long unreadCount(AuthUser caller) {
        return notifications.countByRecipientIdAndReadFalse(caller.id());
    }

    public void markRead(AuthUser caller, Long id) {
        Notification n = notifications.findById(id)
                .filter(x -> x.getRecipient().getId().equals(caller.id()))
                .orElseThrow(() -> ApiException.notFound("Notification"));
        n.setRead(true);
    }

    public void markAllRead(AuthUser caller) {
        notifications.markAllRead(caller.id());
    }
}
