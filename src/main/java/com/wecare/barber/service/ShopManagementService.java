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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;

/** Everything a shop owner does: register the shop, set hours, add services with price + duration. */
@Service
@Transactional
public class ShopManagementService {

    private final ShopRepository shops;
    private final UserRepository users;
    private final ServiceOfferingRepository offerings;
    private final BookingRepository bookings;
    private final ReviewRepository reviews;
    private final DepositService deposits;
    private final NotificationService notifications;
    private final BookingPolicy policy;

    private final String defaultTimeZone;
    private final Clock clock;

    public ShopManagementService(ShopRepository shops, UserRepository users,
                                 ServiceOfferingRepository offerings, BookingRepository bookings,
                                 ReviewRepository reviews, DepositService deposits,
                                 NotificationService notifications, BookingPolicy policy,
                                 @Value("${app.region.time-zone}") String defaultTimeZone, Clock clock) {
        this.defaultTimeZone = defaultTimeZone;
        this.clock = clock;
        this.shops = shops;
        this.users = users;
        this.offerings = offerings;
        this.bookings = bookings;
        this.reviews = reviews;
        this.deposits = deposits;
        this.notifications = notifications;
        this.policy = policy;
    }

    public ShopResponse createShop(AuthUser owner, ShopRequest req) {
        User user = users.findById(owner.id()).orElseThrow(() -> ApiException.notFound("User"));
        Shop shop = new Shop(user, req.name());
        shop.setTimeZone(defaultTimeZone);
        apply(shop, req);
        // Sensible default week (Sat-Thu 10:00-22:00, Friday 14:00-23:00); owner can change it.
        for (var day : java.time.DayOfWeek.values()) {
            boolean friday = day == java.time.DayOfWeek.FRIDAY;
            shop.getWorkingHours().add(new WorkingHours(shop, day,
                    friday ? LocalTime.of(14, 0) : LocalTime.of(10, 0),
                    friday ? LocalTime.of(23, 0) : LocalTime.of(22, 0), false));
        }
        return ShopResponse.of(shops.save(shop), true);
    }

    @Transactional(readOnly = true)
    public List<ShopResponse> myShops(AuthUser owner) {
        List<Shop> mine = shops.findByOwnerId(owner.id());
        var ratings = reviews.ratingsFor(mine.stream().map(Shop::getId).toList());
        return mine.stream().map(s -> {
            var r = ratings.getOrDefault(s.getId(), ReviewRepository.Rating.NONE);
            return ShopResponse.of(s, true, r.average(), r.count());
        }).toList();
    }

    public ShopResponse updateShop(AuthUser owner, Long shopId, ShopRequest req) {
        Shop shop = ownedShop(owner, shopId);
        shop.setName(req.name());
        apply(shop, req);
        return ShopResponse.of(shop, true);
    }

    public ShopResponse setActive(AuthUser owner, Long shopId, boolean active) {
        Shop shop = ownedShop(owner, shopId);
        shop.setActive(active);
        return ShopResponse.of(shop, true);
    }

    public ShopResponse replaceWorkingHours(AuthUser owner, Long shopId, WorkingHoursList req) {
        Shop shop = ownedShop(owner, shopId);
        var seen = new HashSet<java.time.DayOfWeek>();
        for (WorkingHoursRequest d : req.days()) {
            if (!seen.add(d.dayOfWeek())) {
                throw ApiException.badRequest("Duplicate day " + d.dayOfWeek());
            }
            if (!d.closed() && (d.openTime() == null || d.closeTime() == null || !d.openTime().isBefore(d.closeTime()))) {
                throw ApiException.badRequest(d.dayOfWeek() + ": openTime must be before closeTime");
            }
        }
        shop.getWorkingHours().clear();
        shops.flush(); // delete old rows before inserting new ones (unique shop/day)
        for (WorkingHoursRequest d : req.days()) {
            shop.getWorkingHours().add(new WorkingHours(shop, d.dayOfWeek(), d.openTime(), d.closeTime(), d.closed()));
        }
        return ShopResponse.of(shop, true);
    }

    public ServiceResponse addService(AuthUser owner, Long shopId, ServiceRequest req) {
        Shop shop = ownedShop(owner, shopId);
        checkAudience(shop, req.category());
        ServiceOffering o = new ServiceOffering(shop);
        apply(o, req);
        shop.getServices().add(o);
        return ServiceResponse.of(offerings.save(o));
    }

    public ServiceResponse updateService(AuthUser owner, Long shopId, Long serviceId, ServiceRequest req) {
        ServiceOffering o = ownedService(owner, shopId, serviceId);
        checkAudience(o.getShop(), req.category());
        apply(o, req);
        return ServiceResponse.of(o);
    }

    /** Soft delete: past bookings keep referencing the service. */
    public void removeService(AuthUser owner, Long shopId, Long serviceId) {
        ownedService(owner, shopId, serviceId).setActive(false);
    }

    @Transactional(readOnly = true)
    public List<BookingResponse> shopBookings(AuthUser owner, Long shopId, LocalDate from, LocalDate to) {
        Shop shop = ownedShop(owner, shopId);
        // No date given: "today" in the shop's own time zone, not the server's (which may be UTC).
        LocalDate start = from != null ? from : LocalDate.now(clock.withZone(ZoneId.of(shop.getTimeZone())));
        LocalDate end = to != null ? to : start;
        return bookings.findByShopIdAndStartTimeBetweenOrderByStartTime(shopId, start.atStartOfDay(),
                end.plusDays(1).atStartOfDay()).stream()
                .map(b -> BookingResponse.of(b, policy.freeCancellationHours())).toList();
    }

    public BookingResponse updateBookingStatus(AuthUser owner, Long bookingId, BookingStatus status) {
        // Locked so it can't race the customer cancelling the same booking (see BookingService.ownBooking).
        Booking b = bookings.findByIdForUpdate(bookingId).orElseThrow(() -> ApiException.notFound("Booking"));
        ownedShop(owner, b.getShop().getId());
        if (status == BookingStatus.PENDING) {
            throw ApiException.badRequest("Cannot move a booking back to PENDING");
        }
        if (status == BookingStatus.NO_SHOW && b.getStatus() == BookingStatus.COMPLETED) {
            // Bookings are marked completed automatically a few hours after they end (BookingLifecycleJob), so the
            // barber can still correct one to a no-show for 2 days, as long as the customer hasn't rated it.
            LocalDate shopToday = LocalDate.now(clock.withZone(ZoneId.of(b.getShop().getTimeZone())));
            if (reviews.existsByBookingId(b.getId()) || b.getEndTime().toLocalDate().plusDays(2).isBefore(shopToday)) {
                throw ApiException.badRequest("This booking can no longer be marked as a no-show");
            }
            b.setStatus(BookingStatus.NO_SHOW);
            deposits.onNoShow(b);
            return BookingResponse.of(b, policy.freeCancellationHours());
        }
        if (!b.getStatus().blocksSlot()) {
            throw ApiException.badRequest("Booking is already " + b.getStatus());
        }
        if (status == BookingStatus.CONFIRMED && b.getStatus() != BookingStatus.PENDING) {
            throw ApiException.badRequest("Booking is already CONFIRMED");
        }
        b.setStatus(status);
        switch (status) {
            case CONFIRMED -> {
                deposits.requestDeposit(b);
                // With a fee due the customer already got "confirmed, pay the booking fee" (DEPOSIT_DUE).
                if (b.getDepositStatus() != DepositStatus.DUE) {
                    notifications.notify(b.getCustomer(), NotificationType.BOOKING_CONFIRMED, b, null);
                }
            }
            case CANCELLED -> deposits.onShopCancel(b);
            case NO_SHOW -> deposits.onNoShow(b);
            case COMPLETED -> notifications.notify(b.getCustomer(), NotificationType.REVIEW_REQUEST, b, null);
            default -> { }
        }
        return BookingResponse.of(b, policy.freeCancellationHours());
    }

    // ---------- helpers ----------

    Shop ownedShop(AuthUser owner, Long shopId) {
        Shop shop = shops.findById(shopId).orElseThrow(() -> ApiException.notFound("Shop"));
        if (owner.role() != Role.ADMIN && !shop.getOwner().getId().equals(owner.id())) {
            throw ApiException.forbidden();
        }
        return shop;
    }

    private ServiceOffering ownedService(AuthUser owner, Long shopId, Long serviceId) {
        ownedShop(owner, shopId);
        ServiceOffering o = offerings.findById(serviceId).orElseThrow(() -> ApiException.notFound("Service"));
        if (!o.getShop().getId().equals(shopId)) {
            throw ApiException.notFound("Service");
        }
        return o;
    }

    /** Keeps men's and women's services (and packages) apart. */
    private static void checkAudience(Shop shop, ServiceCategory category) {
        if (!category.allowedIn(shop.getShopType())) {
            throw ApiException.badRequest("\"" + category.getDisplayName() + "\" can't be offered by a "
                    + shop.getShopType() + " shop. Set the shop type to UNISEX to offer both.");
        }
    }

    private static void apply(Shop shop, ShopRequest r) {
        shop.setDescription(r.description());
        if (r.shopType() != null) shop.setShopType(r.shopType());
        shop.setPhone(r.phone());
        shop.setLogoUrl(r.logoUrl());
        shop.setAddress(r.address());
        shop.setCity(r.city());
        if (r.timeZone() != null) {
            try {
                shop.setTimeZone(ZoneId.of(r.timeZone()).getId());
            } catch (DateTimeException e) {
                throw ApiException.badRequest("Unknown timeZone " + r.timeZone());
            }
        }
        shop.setLatitude(r.latitude());
        shop.setLongitude(r.longitude());
        if (r.chairs() != null) shop.setChairs(r.chairs());
        if (r.slotIntervalMinutes() != null) shop.setSlotIntervalMinutes(r.slotIntervalMinutes());
        if (r.homeServiceAvailable() != null) shop.setHomeServiceAvailable(r.homeServiceAvailable());
        if (r.homeServiceFee() != null) shop.setHomeServiceFee(r.homeServiceFee());
        if (r.homeServiceRadiusKm() != null) shop.setHomeServiceRadiusKm(r.homeServiceRadiusKm());
    }

    private static void apply(ServiceOffering o, ServiceRequest r) {
        o.setCategory(r.category());
        o.setName(r.name());
        o.setDescription(r.description());
        o.setPrice(r.price());
        o.setDurationMinutes(r.durationMinutes());
        o.setAvailableAtHome(Boolean.TRUE.equals(r.availableAtHome()) || r.category() == ServiceCategory.HOME_BARBERING
                || r.category() == ServiceCategory.HOME_SALON);
        o.setActive(true);
    }
}
