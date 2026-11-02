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
}
