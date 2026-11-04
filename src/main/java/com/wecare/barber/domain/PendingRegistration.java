package com.wecare.barber.domain;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * A sign-up waiting for its emailed code. No account exists yet: the user row is only created once the code is
 * typed in, so nobody can register an address they don't own. Only a hash of the code is stored.
 */
@Entity
@Table(name = "pending_registrations")
public class PendingRegistration {

    /** Random UUID the app sends back with the code. */
    @Id
    @Column(length = 36)
    private String id;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String passwordHash;

    @Column(nullable = false)
    private String fullName;

    private String phone;

    @Column(nullable = false)
    private String username;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    /** Shop owners: where they work and the ID they sent with the form. The ID files wait here until the email code. */
    @Embedded
    private OwnerLocation location;

    @Column(length = 30)
    private String idNumber;

    private String idFrontType;

    @Column(length = IdDocument.MAX_BYTES)
    private byte[] idFront;

    private String idBackType;

    @Column(length = IdDocument.MAX_BYTES)
    private byte[] idBack;

    @Column(nullable = false, length = 64)
    private String codeHash;

    @Column(nullable = false)
    private Instant expiresAt;

    @Column(nullable = false)
    private Instant lastSentAt;

    private int attempts;

    private int sends;

    /** Set after too many wrong codes: this address can't ask for new codes until then. */
    private Instant lockedUntil;

    protected PendingRegistration() {
    }

    public PendingRegistration(String id, String email) {
        this.id = id;
        this.email = email;
    }

    /** The details typed on the sign-up form. A corrected form replaces the old details of the same email. */
    public void setDetails(String passwordHash, String fullName, String phone, String username, Role role) {
        this.passwordHash = passwordHash;
        this.fullName = fullName;
        this.phone = phone;
        this.username = username;
        this.role = role;
    }

    /** A shop owner's location and ID; null for customers. A corrected form replaces the old ones. */
    public void setOwnerDetails(OwnerLocation location, OwnerId id) {
        this.location = location;
        this.idNumber = id == null ? null : id.number();
        this.idFrontType = id == null ? null : id.front().contentType();
        this.idFront = id == null ? null : id.front().data();
        this.idBackType = id == null || id.back() == null ? null : id.back().contentType();
        this.idBack = id == null || id.back() == null ? null : id.back().data();
    }

    /** The ID sent with the sign-up form, or null (customers). */
    public OwnerId getOwnerId() {
        if (idNumber == null || idFront == null) return null;
        return new OwnerId(idNumber, new OwnerId.File(idFrontType, idFront),
                idBack == null ? null : new OwnerId.File(idBackType, idBack));
    }

    public OwnerLocation getLocation() { return location; }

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
    public void addAttempt() { this.attempts++; }

    public String getId() { return id; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public String getFullName() { return fullName; }
    public String getPhone() { return phone; }
    public String getUsername() { return username; }
    public Role getRole() { return role; }
    public String getCodeHash() { return codeHash; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getLastSentAt() { return lastSentAt; }
    public Instant getLockedUntil() { return lockedUntil; }
    public int getAttempts() { return attempts; }
    public int getSends() { return sends; }
}
