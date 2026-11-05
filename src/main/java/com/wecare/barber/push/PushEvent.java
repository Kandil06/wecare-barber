package com.wecare.barber.push;

import com.wecare.barber.domain.NotificationType;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Published by NotificationService inside its transaction; {@link PushDispatcher} sends it after the commit.
 * Holds plain values (no entities), so the sending thread never touches a closed Hibernate session.
 */
public record PushEvent(Long recipientId, NotificationType type, Long bookingId, String shopName,
                        LocalDateTime bookingStart, BigDecimal amount, String note) {
}
