package com.wecare.barber.service;

import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.BookingStatus;
import com.wecare.barber.domain.IdVerification;
import com.wecare.barber.domain.Role;
import com.wecare.barber.domain.Shop;
import com.wecare.barber.domain.User;
import com.wecare.barber.repo.BookingRepository;
import com.wecare.barber.repo.FavoriteRepository;
import com.wecare.barber.repo.DeviceTokenRepository;
import com.wecare.barber.repo.IdDocumentRepository;
import com.wecare.barber.repo.IdVerificationRepository;
import com.wecare.barber.repo.NotificationRepository;
import com.wecare.barber.repo.ShopRepository;
import com.wecare.barber.repo.UserRepository;
import com.wecare.barber.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Account deletion, required by Google Play and the App Store.
 *
 * <p>What is erased: name, email, username, phone, password, notifications, favourite shops, home addresses
 * and notes on bookings, and (for shop owners) the ID
 * number and ID photos. Open bookings are cancelled with the normal deposit rules, and the owner's shops are
 * hidden (and removed from everyone's favourites). The user row itself stays, anonymised as "Deleted user", because past bookings and reviews point to
 * it and shops need those numbers to add up. The privacy policy (privacy.html) describes exactly this.
 */
@Service
public class AccountDeletionService {

    private static final Logger log = LoggerFactory.getLogger(AccountDeletionService.class);
    private static final List<BookingStatus> OPEN = List.of(BookingStatus.PENDING, BookingStatus.CONFIRMED);

    private final UserRepository users;
    private final BookingRepository bookings;
    private final ShopRepository shops;
    private final NotificationRepository notifications;
    private final FavoriteRepository favorites;
    private final IdVerificationRepository verifications;
    private final IdDocumentRepository documents;
    private final PastFeeService pastFees;
    private final PasswordEncoder encoder;
    private final Clock clock;
    private final DeviceTokenRepository deviceTokens;

    public AccountDeletionService(UserRepository users, BookingRepository bookings, ShopRepository shops,
                                  NotificationRepository notifications, IdVerificationRepository verifications,
                                  IdDocumentRepository documents, PastFeeService pastFees,
                                  PasswordEncoder encoder, Clock clock, FavoriteRepository favorites,
                                  DeviceTokenRepository deviceTokens) {
        this.deviceTokens = deviceTokens;
        this.users = users;
        this.bookings = bookings;
        this.shops = shops;
        this.notifications = notifications;
        this.verifications = verifications;
        this.documents = documents;
        this.pastFees = pastFees;
        this.encoder = encoder;
        this.clock = clock;
        this.favorites = favorites;
    }

    @Transactional
    public void delete(Long userId, String password) {
        User user = users.findById(userId).filter(u -> !u.isDeleted())
                .orElseThrow(() -> ApiException.notFound("User"));
        if (!encoder.matches(password, user.getPasswordHash())) {
            throw ApiException.badRequest("Password is wrong");
        }
        if (user.getRole() == Role.ADMIN) {
            // Stops the platform from losing its only admin by accident; remove admins in the database.
            throw ApiException.badRequest("Admin accounts can't be deleted from the app");
        }

        // The customer's own bookings: open ones are cancelled with the same rules as cancelling by hand,
        // and the home address and notes are wiped from all of them.
        for (Booking b : bookings.findByCustomerIdForUpdate(userId)) {
            if (b.getStatus().blocksSlot()) {
                pastFees.onCustomerCancel(b);
                b.setStatus(BookingStatus.CANCELLED);
            }
            b.setHomeAddress(null);
            b.setHomeLatitude(null);
            b.setHomeLongitude(null);
            b.setNotes(null);
        }

        // A shop owner's shops disappear from search; their customers are told and refunded.
        for (Shop shop : shops.findByOwnerId(userId)) {
            shop.setActive(false);
            for (Booking b : bookings.findByShopIdAndStatusInForUpdate(shop.getId(), OPEN)) {
                pastFees.onShopCancel(b);
                b.setStatus(BookingStatus.CANCELLED);
            }
        }

        // ID number and photos: deleted for good.
        for (IdVerification v : verifications.findByUserId(userId)) {
            documents.deleteByVerification(v.getId());
            verifications.delete(v);
        }

        notifications.deleteByRecipient(userId);
        deviceTokens.deleteByUser(userId); // no more pushes to their phones

        // Favourites: the user's own, and other people's that point at this owner's (now hidden) shops.
        favorites.deleteByUser(userId);
        favorites.deleteByShopOwner(userId);

        String tag = "deleted-" + userId;
        user.setEmail(tag + "@deleted.invalid");
        user.setUsername(tag);
        user.setFullName("Deleted user");
        user.setPhone(null);
        user.setLocation(null); // where the barber works is personal data too
        user.setPasswordHash(encoder.encode(UUID.randomUUID().toString())); // nobody knows it, so no login
        user.setVerificationStatus(null);
        user.setDeletedAt(Instant.now(clock));
        user.bumpTokenVersion();
        log.info("Deleted account {}", userId);
    }
}
