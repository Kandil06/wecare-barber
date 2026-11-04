package com.wecare.barber.domain;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * One pending "forgot password" request: a 6-digit code was emailed to the account's address.
 * Kept apart from LoginChallenge on purpose, so a reset code can never be used to log in (and a login code
 * can never reset a password). Only a hash of the code is stored. One pending reset per account.
 */
@Entity
@Table(name = "password_resets", indexes = @Index(columnList = "user_id", unique = true))
public class PasswordReset {

    /** Random UUID the app sends back with the code. */
    @Id
    @Column(length = 36)
    private String id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private User user;

    @Column(nullable = false, length = 64)
    private String codeHash;

    @Column(nullable = false)
    private Instant expiresAt;

    @Column(nullable = false)
    private Instant lastSentAt;

    private int attempts;

    private int sends;

    /** Set after too many wrong codes: no new reset code can be requested for this account until then. */
    private Instant lockedUntil;

    protected PasswordReset() {
    }

    public PasswordReset(String id, User user) {
        this.id = id;
        this.user = user;
    }

    /** A new code was emailed. Wrong guesses are NOT reset, so asking for new codes can't give more tries. */
    public void newCode(String codeHash, Instant now, Instant expiresAt) {
        this.codeHash = codeHash;
        this.lastSentAt = now;
        this.expiresAt = expiresAt;
        this.sends++;
    }

    public boolean isLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    public void lock(Instant until) { this.lockedUntil = until; }
    public Instant getLockedUntil() { return lockedUntil; }

    public String getId() { return id; }
    public User getUser() { return user; }
    public String getCodeHash() { return codeHash; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getLastSentAt() { return lastSentAt; }
    public int getAttempts() { return attempts; }
    public int getSends() { return sends; }
    public void addAttempt() { this.attempts++; }
}
