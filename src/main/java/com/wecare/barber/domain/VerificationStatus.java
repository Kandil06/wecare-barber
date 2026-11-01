package com.wecare.barber.domain;

/** ID check for shop owners. Their shops are only shown to customers once APPROVED. */
public enum VerificationStatus {
    NOT_SUBMITTED,
    PENDING,
    APPROVED,
    REJECTED
}
