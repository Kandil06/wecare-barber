package com.wecare.barber.domain;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * A phone or browser where the user ticked "trust this device", so logins there skip the email code
 * until {@code expiresAt}. Only a SHA-256 hash of the device token is stored.
 */
@Entity
@Table(name = "trusted_devices", indexes = @Index(columnList = "user_id"))
public class TrustedDevice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private User user;

    @Column(nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(nullable = false)
    private Instant expiresAt;

    private Instant createdAt = Instant.now();

    protected TrustedDevice() {
    }

    public TrustedDevice(User user, String tokenHash, Instant expiresAt) {
        this.user = user;
        this.tokenHash = tokenHash;
        this.expiresAt = expiresAt;
    }

    public Long getId() { return id; }
    public User getUser() { return user; }
    public String getTokenHash() { return tokenHash; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getCreatedAt() { return createdAt; }
}
