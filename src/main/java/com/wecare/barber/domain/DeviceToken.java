package com.wecare.barber.domain;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * A phone (or browser) that can receive push notifications for a user. The token comes from Firebase Cloud
 * Messaging on the device; one token belongs to one user at a time (the last one who logged in on that phone).
 */
@Entity
@Table(name = "device_tokens", indexes = @Index(columnList = "user_id"))
public class DeviceToken {

    public static final int MAX_TOKEN_LENGTH = 4096;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private User user;

    @Column(nullable = false, unique = true, length = MAX_TOKEN_LENGTH)
    private String token;

    /** android, ios or web. */
    @Column(nullable = false, length = 16)
    private String platform;

    /** The app's language on this device ("en" / "ar"), so pushes match the screen. Null = send both. */
    @Column(length = 8)
    private String language;

    private Instant createdAt = Instant.now();

    private Instant lastSeenAt = Instant.now();

    protected DeviceToken() {
    }

    public DeviceToken(User user, String token, String platform, String language) {
        this.user = user;
        this.token = token;
        this.platform = platform;
        this.language = language;
    }

    public Long getId() { return id; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public String getToken() { return token; }
    public String getPlatform() { return platform; }
    public void setPlatform(String platform) { this.platform = platform; }
    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(Instant lastSeenAt) { this.lastSeenAt = lastSeenAt; }
}
