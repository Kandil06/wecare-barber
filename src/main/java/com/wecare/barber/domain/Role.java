package com.wecare.barber.domain;

/**
 * CUSTOMER books appointments, SHOP_OWNER registers and manages a barber shop / salon.
 * MODERATOR only approves or rejects shop owners' IDs, bans or unbans accounts, and handles reported reviews.
 * ADMIN can do everything a moderator can, plus the rest of the platform settings.
 */
public enum Role {
    CUSTOMER,
    SHOP_OWNER,
    ADMIN,
    MODERATOR;

    /** Can work the moderation queues (IDs, bans, reported reviews). */
    public boolean canModerate() {
        return this == ADMIN || this == MODERATOR;
    }
}
