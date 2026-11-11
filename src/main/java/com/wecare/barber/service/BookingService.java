package com.wecare.barber.service;

import com.wecare.barber.domain.*;
import com.wecare.barber.dto.Dtos.*;
import com.wecare.barber.repo.BookingRepository;
import com.wecare.barber.repo.ReviewRepository;
import com.wecare.barber.repo.ServiceOfferingRepository;
import com.wecare.barber.repo.ShopRepository;
import com.wecare.barber.repo.UserRepository;
import com.wecare.barber.security.AuthUser;
import com.wecare.barber.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashSet;
import java.util.List;

@Service
public class BookingService {

    private final ShopRepository shops;
    private final ServiceOfferingRepository offerings;
    private final BookingRepository bookings;
    private final ReviewRepository reviews;
    private final UserRepository users;
    private final AvailabilityService availability;
    private final BookingPolicy policy;
    private final DepositService deposits;
    private final NotificationService notifications;
    private final Clock clock;

    /** A booking can be moved at most this many times. */
    static final int MAX_RESCHEDULES = 2;

    public BookingService(ShopRepository shops, ServiceOfferingRepository offerings, BookingRepository bookings,
                          ReviewRepository reviews, UserRepository users, AvailabilityService availability,
                          BookingPolicy policy, DepositService deposits, NotificationService notifications,
                          Clock clock) {
        this.shops = shops;
        this.offerings = offerings;
        this.bookings = bookings;
        this.reviews = reviews;
        this.users = users;
        this.availability = availability;
        this.policy = policy;
        this.deposits = deposits;
        this.notifications = notifications;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ShopResponse shopDetails(Long shopId) {
        Shop shop = shops.findById(shopId).filter(Shop::isListed).orElseThrow(() -> ApiException.notFound("Shop"));
        var rating = reviews.ratingsFor(List.of(shopId)).getOrDefault(shopId, ReviewRepository.Rating.NONE);
        return ShopResponse.of(shop, false, rating.average(), rating.count());
    }

    @Transactional(readOnly = true)
    public List<ReviewResponse> reviews(Long shopId) {
        shops.findById(shopId).filter(Shop::isListed).orElseThrow(() -> ApiException.notFound("Shop"));
        return reviews.findByShopIdAndHiddenAtIsNullOrderByCreatedAtDesc(shopId).stream().map(ReviewResponse::of).toList();
    }

    /** Any logged-in user can flag a review; it stays visible until the admin decides. */
    @Transactional
    public void reportReview(Long reviewId) {
        Review r = reviews.findById(reviewId).filter(x -> x.getHiddenAt() == null)
                .orElseThrow(() -> ApiException.notFound("Review"));
        r.setReportedAt(Instant.now());
    }

    @Transactional(readOnly = true)
    public List<ReportedReviewResponse> reportedReviews() {
        return reviews.findByReportedAtIsNotNullAndHiddenAtIsNullOrderByReportedAtAsc().stream()
                .map(ReportedReviewResponse::of).toList();
    }

    /** Admin decision on a reported review: hide removes it from the shop, keep clears the report. */
    @Transactional
    public void moderateReview(Long reviewId, boolean hide) {
        Review r = reviews.findById(reviewId).orElseThrow(() -> ApiException.notFound("Review"));
        if (hide) r.setHiddenAt(Instant.now());
        else r.setReportedAt(null);
    }

    /** Only the customer, only after the appointment is completed, and once per booking. */
    @Transactional
    public ReviewResponse addReview(AuthUser caller, Long bookingId, ReviewRequest req) {
        Booking b = ownBooking(caller, bookingId);
        if (b.getStatus() != BookingStatus.COMPLETED) {
            throw ApiException.badRequest("You can rate a booking once the appointment is completed");
        }
        if (reviews.existsByBookingId(bookingId)) {
            throw ApiException.conflict("You have already rated this booking");
        }
        String comment = req.comment() == null || req.comment().isBlank() ? null : req.comment().trim();
        return ReviewResponse.of(reviews.save(new Review(b, req.rating(), comment)));
    }

    /** Free start times for the chosen services on a date (total duration = sum of service durations). */
    @Transactional(readOnly = true)
    public SlotsResponse slots(Long shopId, LocalDate date, List<Long> serviceIds, boolean atHome) {
        Shop shop = shops.findById(shopId).filter(Shop::isListed).orElseThrow(() -> ApiException.notFound("Shop"));
        List<ServiceOffering> chosen = resolveServices(shop, serviceIds, atHome);
        int duration = chosen.stream().mapToInt(ServiceOffering::getDurationMinutes).sum();
        BigDecimal total = total(shop, chosen, atHome);
        BigDecimal fee = deposits.enabled() ? policy.deposit(total) : BigDecimal.ZERO;
        return new SlotsResponse(shopId, date, duration, total, fee, availability.freeSlots(shop, date, duration));
    }

    @Transactional
    public BookingResponse create(AuthUser caller, CreateBookingRequest req) {
        // Row lock on the shop: concurrent bookings for the same shop are checked one at a time.
        Shop shop = shops.findByIdForUpdate(req.shopId()).filter(Shop::isListed)
                .orElseThrow(() -> ApiException.notFound("Shop"));
        List<ServiceOffering> chosen = resolveServices(shop, req.serviceIds(), req.atHome());

        if (req.atHome()) {
            if (req.homeAddress() == null || req.homeAddress().isBlank()) {
                throw ApiException.badRequest("homeAddress is required for home service");
            }
            if (req.homeLatitude() != null && req.homeLongitude() != null
                    && SearchService.haversineKm(shop.getLatitude(), shop.getLongitude(),
                    req.homeLatitude(), req.homeLongitude()) > shop.getHomeServiceRadiusKm()) {
                throw ApiException.badRequest("Address is outside this shop's home-service area");
            }
        }

        int duration = chosen.stream().mapToInt(ServiceOffering::getDurationMinutes).sum();
        if (!availability.isFree(shop, req.startTime(), duration)) {
            throw ApiException.conflict("That time is no longer available, please choose another slot");
        }

        User customer = users.findById(caller.id()).orElseThrow(() -> ApiException.notFound("User"));
        Booking b = new Booking(shop, customer);
        b.getServices().addAll(chosen);
        b.setStartTime(req.startTime());
        b.setEndTime(req.startTime().plusMinutes(duration));
        b.setTotalPrice(total(shop, chosen, req.atHome()));
        b.setAtHome(req.atHome());
        b.setHomeAddress(req.homeAddress());
        b.setHomeLatitude(req.homeLatitude());
        b.setHomeLongitude(req.homeLongitude());
        b.setNotes(req.notes());
        // Due only after the barber confirms (see DepositService.requestDeposit).
        // Without online payments there is no deposit: the customer pays the full price at the shop.
        b.setDepositAmount(deposits.enabled() ? policy.deposit(b.getTotalPrice()) : BigDecimal.ZERO);
        Booking saved = bookings.save(b);
        notifications.notify(shop.getOwner(), NotificationType.NEW_BOOKING, saved, null);
        return response(saved);
    }

    @Transactional(readOnly = true)
    public List<BookingResponse> mine(AuthUser caller) {
        return bookings.findByCustomerIdOrderByStartTimeDesc(caller.id()).stream().map(this::response).toList();
    }

    @Transactional
    public BookingResponse cancel(AuthUser caller, Long bookingId) {
        Booking b = ownBooking(caller, bookingId);
        if (!b.getStatus().blocksSlot()) {
            throw ApiException.badRequest("Booking is already " + b.getStatus());
        }
        deposits.onCustomerCancel(b);
        b.setStatus(BookingStatus.CANCELLED);
        return response(b);
    }

    /**
     * Moves the booking to a new start time. Same services, duration and price; status and deposit stay as they are.
     * Only inside the free-cancellation window (so it can't be used to dodge the late-cancel rule) and at most
     * {@link #MAX_RESCHEDULES} times.
     */
    @Transactional
    public BookingResponse reschedule(AuthUser caller, Long bookingId, LocalDateTime newStart) {
        Booking b = ownBookingForUpdate(caller, bookingId);
        // Same shop row lock as create(): bookings and reschedules for one shop are checked one at a time.
        Shop shop = shops.findByIdForUpdate(b.getShop().getId()).orElseThrow(() -> ApiException.notFound("Shop"));

        if (b.getStatus() != BookingStatus.PENDING && b.getStatus() != BookingStatus.CONFIRMED) {
            throw ApiException.badRequest("Booking is already " + b.getStatus() + " and can't be rescheduled");
        }
        if (b.getRescheduleCount() >= MAX_RESCHEDULES) {
            throw ApiException.badRequest("This booking has already been rescheduled " + MAX_RESCHEDULES
                    + " times. Please cancel it and book again");
        }
        LocalDateTime now = shopNow(shop);
        if (!policy.refundable(now, b.getStartTime())) {
            throw ApiException.badRequest("Bookings can only be rescheduled more than "
                    + policy.freeCancellationHours() + " hours before they start");
        }
        if (newStart == null || !newStart.isAfter(now)) {
            throw ApiException.badRequest("Choose a time in the future");
        }
        if (newStart.equals(b.getStartTime())) {
            throw ApiException.badRequest("The booking is already at that time");
        }
        int duration = (int) Duration.between(b.getStartTime(), b.getEndTime()).toMinutes();
        if (!availability.isFreeIgnoring(shop, newStart, duration, b.getId())) {
            throw ApiException.conflict("That time is no longer available, please choose another slot");
        }

        b.setStartTime(newStart);
        b.setEndTime(newStart.plusMinutes(duration));
        b.setRescheduleCount(b.getRescheduleCount() + 1);
        b.setReminderSentAt(null); // remind the customer again for the new time
        notifications.notify(shop.getOwner(), NotificationType.BOOKING_RESCHEDULED, b, null);
        return response(b);
    }

    @Transactional
    public BookingResponse payDeposit(AuthUser caller, Long bookingId, PaymentMethod method) {
        Booking b = ownBooking(caller, bookingId);
        String checkoutUrl = deposits.pay(b, method);
        return response(b).withCheckoutUrl(checkoutUrl);
    }

    /** Admin: the customer paid on the payment-link page; mark the booking fee paid. */
    @Transactional
    public BookingResponse markDepositPaidByAdmin(Long bookingId, String reference) {
        Booking b = bookings.findByIdForUpdate(bookingId).orElseThrow(() -> ApiException.notFound("Booking"));
        deposits.markPaidByAdmin(b, reference);
        return response(b);
    }

    /**
     * The caller's booking, row-locked until the transaction ends. A customer cancel, the shop's
     * confirm/cancel/no-show and a double-tapped review or payment then run one after the other,
     * so none of them overwrites the other's status or deposit change.
     */
    private Booking ownBooking(AuthUser caller, Long bookingId) {
        return bookings.findByIdForUpdate(bookingId)
                .filter(b -> b.getCustomer().getId().equals(caller.id()))
                .orElseThrow(() -> ApiException.notFound("Booking"));
    }

    private Booking ownBookingForUpdate(AuthUser caller, Long bookingId) {
        return bookings.findByIdForUpdate(bookingId)
                .filter(b -> b.getCustomer().getId().equals(caller.id()))
                .orElseThrow(() -> ApiException.notFound("Booking"));
    }

    private LocalDateTime shopNow(Shop shop) {
        return LocalDateTime.now(clock.withZone(ZoneId.of(shop.getTimeZone())));
    }

    /** Mirrors the checks in {@link #reschedule}, except the new time. */
    private boolean canReschedule(Booking b) {
        return (b.getStatus() == BookingStatus.PENDING || b.getStatus() == BookingStatus.CONFIRMED)
                && b.getRescheduleCount() < MAX_RESCHEDULES
                && policy.refundable(shopNow(b.getShop()), b.getStartTime());
    }

    private BookingResponse response(Booking b) {
        return BookingResponse.of(b, policy.freeCancellationHours(), canReschedule(b));
    }

    private List<ServiceOffering> resolveServices(Shop shop, List<Long> serviceIds, boolean atHome) {
        if (serviceIds == null || serviceIds.isEmpty()) {
            throw ApiException.badRequest("Choose at least one service");
        }
        var ids = new LinkedHashSet<>(serviceIds);
        List<ServiceOffering> chosen = offerings.findByShopIdAndIdIn(shop.getId(), ids).stream()
                .filter(ServiceOffering::isActive).toList();
        if (chosen.size() != ids.size()) {
            throw ApiException.badRequest("One or more services are not offered by this shop");
        }
        if (atHome) {
            if (!shop.isHomeServiceAvailable()) {
                throw ApiException.badRequest("This shop does not offer home service");
            }
            if (chosen.stream().anyMatch(o -> !o.isAvailableAtHome())) {
                throw ApiException.badRequest("Some selected services are not available at home");
            }
        }
        return chosen;
    }

    private static BigDecimal total(Shop shop, List<ServiceOffering> chosen, boolean atHome) {
        BigDecimal sum = chosen.stream().map(ServiceOffering::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add);
        return atHome ? sum.add(shop.getHomeServiceFee()) : sum;
    }
}
