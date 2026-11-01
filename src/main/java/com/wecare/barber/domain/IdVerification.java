package com.wecare.barber.domain;

import jakarta.persistence.*;

import java.time.Instant;

/** One ID submission by a shop owner, reviewed by an admin. The images are in {@link IdDocument}. */
@Entity
@Table(name = "id_verifications", indexes = @Index(columnList = "status,submittedAt"))
public class IdVerification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private User user;

    /** National ID or passport number, as typed by the owner. */
    @Column(nullable = false, length = 30)
    private String idNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private VerificationStatus status = VerificationStatus.PENDING;

    @Column(length = 500)
    private String rejectionReason;

    private Instant submittedAt = Instant.now();
    private Instant reviewedAt;

    /** Email of the admin who approved or rejected it. */
    private String reviewedBy;

    protected IdVerification() {
    }

    public IdVerification(User user, String idNumber) {
        this.user = user;
        this.idNumber = idNumber;
    }

    public Long getId() { return id; }
    public User getUser() { return user; }
    public String getIdNumber() { return idNumber; }
    public VerificationStatus getStatus() { return status; }
    public void setStatus(VerificationStatus status) { this.status = status; }
    public String getRejectionReason() { return rejectionReason; }
    public void setRejectionReason(String rejectionReason) { this.rejectionReason = rejectionReason; }
    public Instant getSubmittedAt() { return submittedAt; }
    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant reviewedAt) { this.reviewedAt = reviewedAt; }
    public String getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(String reviewedBy) { this.reviewedBy = reviewedBy; }
}
