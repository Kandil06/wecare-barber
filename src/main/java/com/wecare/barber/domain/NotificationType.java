package com.wecare.barber.domain;

/** The apps build the message text from the type, in the user's language. */
public enum NotificationType {
    /** Barber confirmed: pay the deposit. */
    DEPOSIT_DUE,
    /** The shop cancelled the booking. */
    BOOKING_CANCELLED_BY_SHOP,
    /** Deposit returned after an early cancellation. */
    DEPOSIT_REFUNDED,
    /** Appointment done: leave a rating. */
    REVIEW_REQUEST,
    /** To admins: a shop owner sent their ID. */
    VERIFICATION_SUBMITTED,
    /** To the owner: ID approved, shops are now visible. */
    VERIFICATION_APPROVED,
    /** To the owner: ID rejected; the reason is in the note. */
    VERIFICATION_REJECTED,
    /** To the owner: the customer moved their booking to a new time. */
    BOOKING_RESCHEDULED,
    /** To the customer: a confirmed appointment starts in about 2 hours (BookingReminderJob). */
    BOOKING_REMINDER,
    /** To the customer: the barber confirmed a booking that has no booking fee to pay online. */
    BOOKING_CONFIRMED,
    /** To the shop owner: a customer booked a new appointment (waiting for the barber to confirm). */
    NEW_BOOKING,
    /** To the customer: the barber didn't confirm in time, so the booking was cancelled (BookingLifecycleJob). */
    BOOKING_EXPIRED,
    /** To the customer: a monthly "time for your next visit" nudge (BookingNudgeJob). The note holds the message variant. */
    BOOKING_NUDGE
}
