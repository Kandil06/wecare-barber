package com.wecare.barber.domain;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false, unique = true, length = 60)
    private String username;

    @Column(nullable = false)
    private String passwordHash;

    @Column(nullable = false)
    private String fullName;

    @Column(unique = true)
    private String phone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    /** Shop owners only. Nullable so existing rows survive the schema update; null means NOT_SUBMITTED. */
    @Enumerated(EnumType.STRING)
    private VerificationStatus verificationStatus;

    private Instant createdAt = Instant.now();

    /** Set when the user deletes their account; the row stays (anonymised) so shop booking history adds up. */
    private Instant deletedAt;

    /** Set when a moderator or admin bans the account: it can't log in and its tokens stop working. */
    private Instant bannedAt;

    @Column(length = 500)
    private String banReason;

    /** Where the barber works, typed at sign-up (shop owners only; customers leave it empty). */
    @Embedded
    private OwnerLocation location;

    /** Goes up when every existing token must stop working (password change, ban, deletion). Null on old rows = 0. */
    private Integer tokenVersion;

    /** When this customer last got the monthly "book your next visit" nudge (BookingNudgeJob); null = never. */
    private Instant lastNudgeAt;

    /** How many nudges were sent, so each one uses the next message. Null on old rows = 0. */
    private Integer nudgesSent;

    protected User() {
    }

    public User(String email, String passwordHash, String fullName, String phone, Role role) {
        this(email, passwordHash, fullName, phone, null, role);
    }

    public User(String email, String passwordHash, String fullName, String phone, String username, Role role) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.fullName = fullName;
        this.phone = phone;
        this.username = (username == null || username.isBlank()) ? email.split("@", 2)[0].trim() : username.trim();
        this.role = role;
    }

    public Long getId() { return id; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public Role getRole() { return role; }
    public void setRole(Role role) { this.role = role; }
    public VerificationStatus getVerificationStatus() {
        return verificationStatus == null ? VerificationStatus.NOT_SUBMITTED : verificationStatus;
    }
    public void setVerificationStatus(VerificationStatus verificationStatus) { this.verificationStatus = verificationStatus; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getDeletedAt() { return deletedAt; }
    public boolean isDeleted() { return deletedAt != null; }
    public void setDeletedAt(Instant deletedAt) { this.deletedAt = deletedAt; }
    public Instant getBannedAt() { return bannedAt; }
    public String getBanReason() { return banReason; }
    public boolean isBanned() { return bannedAt != null; }
    public void ban(Instant at, String reason) { this.bannedAt = at; this.banReason = reason; }
    public void unban() { this.bannedAt = null; this.banReason = null; }
    public OwnerLocation getLocation() { return location; }
    public void setLocation(OwnerLocation location) { this.location = location; }
    public Instant getLastNudgeAt() { return lastNudgeAt; }
    public int getNudgesSent() { return nudgesSent == null ? 0 : nudgesSent; }
    public int getTokenVersion() { return tokenVersion == null ? 0 : tokenVersion; }
    public void bumpTokenVersion() { this.tokenVersion = getTokenVersion() + 1; }
}
