package com.wecare.barber.domain;

/** Lifecycle of a booking's deposit. */
public enum DepositStatus {
    /** Waiting for the barber to confirm; nothing to pay yet. */
    NOT_DUE,
    /** Barber confirmed; the customer has been asked to pay. */
    DUE,
    PAID,
    /** Paid, then cancelled at least {@code app.booking.free-cancellation-hours} before the start. */
    REFUNDED,
    /** Paid, then cancelled late or a no-show: the shop keeps it. */
    FORFEITED,
    /** Cancelled before anything was paid. */
    VOID
}
