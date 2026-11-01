package com.wecare.barber.domain;

public enum BookingStatus {
    PENDING,
    CONFIRMED,
    COMPLETED,
    CANCELLED,
    NO_SHOW;

    /** Statuses that occupy a chair. */
    public boolean blocksSlot() {
        return this == PENDING || this == CONFIRMED;
    }
}
