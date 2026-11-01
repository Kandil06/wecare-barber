package com.wecare.barber.service;

import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.Notification;
import com.wecare.barber.domain.NotificationType;
import com.wecare.barber.domain.User;
import com.wecare.barber.dto.Dtos.NotificationResponse;
import com.wecare.barber.repo.NotificationRepository;
import com.wecare.barber.security.AuthUser;
import com.wecare.barber.web.ApiException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * In-app inbox. The apps poll {@code /api/notifications/unread-count}; phone push (FCM / APNs)
 * can be added in {@link #notify} once the Firebase project exists.
 */
@Service
@Transactional
public class NotificationService {

    private final NotificationRepository notifications;

    public NotificationService(NotificationRepository notifications) {
        this.notifications = notifications;
    }

    public void notify(User recipient, NotificationType type, Booking booking, BigDecimal amount) {
        notifications.save(new Notification(recipient, type, booking, amount));
    }

    public void notify(User recipient, NotificationType type, String note) {
        notifications.save(new Notification(recipient, type, note));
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
