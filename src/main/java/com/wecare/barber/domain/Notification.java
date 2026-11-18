package com.wecare.barber.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;

/** In-app notification, shown in the bell inbox. */
@Entity
@Table(name = "notifications", indexes = @Index(columnList = "recipient_id,createdAt"))
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private User recipient;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private NotificationType type;

    @ManyToOne(fetch = FetchType.LAZY)
    private Booking booking;

    /** Amount to pay or refunded, when relevant. */
    @Column(precision = 10, scale = 2)
    private BigDecimal amount;

    /** Extra text: the owner's name for admins, or the rejection reason. */
    @Column(length = 500)
    private String note;

    @Column(name = "is_read")
    private boolean read;

    private Instant createdAt = Instant.now();

    protected Notification() {
    }

    public Notification(User recipient, NotificationType type, Booking booking, BigDecimal amount) {
        this.recipient = recipient;
        this.type = type;
        this.booking = booking;
        this.amount = amount;
    }

    public Notification(User recipient, NotificationType type, Booking booking, String note) {
        this.recipient = recipient;
        this.type = type;
        this.booking = booking;
        this.note = note;
    }

    public Notification(User recipient, NotificationType type, String note) {
        this.recipient = recipient;
        this.type = type;
        this.note = note;
    }

    public Long getId() { return id; }
    public User getRecipient() { return recipient; }
    public NotificationType getType() { return type; }
    public Booking getBooking() { return booking; }
    public BigDecimal getAmount() { return amount; }
    public String getNote() { return note; }
    public boolean isRead() { return read; }
    public void setRead(boolean read) { this.read = read; }
    public Instant getCreatedAt() { return createdAt; }
}
