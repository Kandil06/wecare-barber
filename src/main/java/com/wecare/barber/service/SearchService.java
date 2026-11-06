package com.wecare.barber.service;

import com.wecare.barber.domain.ServiceCategory;
import com.wecare.barber.domain.ServiceOffering;
import com.wecare.barber.domain.Shop;
import com.wecare.barber.domain.ShopType;
import com.wecare.barber.domain.VerificationStatus;
import com.wecare.barber.dto.Dtos.ServiceResponse;
import com.wecare.barber.dto.Dtos.ShopSearchResult;
import com.wecare.barber.dto.Dtos.Slot;
import com.wecare.barber.repo.ReviewRepository;
import com.wecare.barber.repo.ReviewRepository.Rating;
import com.wecare.barber.repo.ShopRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Finds shops by location, service, budget, home service and free slots. */
@Service
public class SearchService {

    private static final double EARTH_RADIUS_KM = 6371.0;

    public enum Sort { RECOMMENDED, DISTANCE, PRICE, RATING }

    public record Criteria(Double lat, Double lng, Double radiusKm, String city, ServiceCategory category,
                           BigDecimal minPrice, BigDecimal maxPrice, ShopType shopType, boolean homeService,
                           LocalDate date, boolean onlyAvailable, Sort sort, int page, int size) {
    }

    private final ShopRepository shops;
    private final AvailabilityService availability;
    private final ReviewRepository reviews;

    public SearchService(ShopRepository shops, AvailabilityService availability, ReviewRepository reviews) {
        this.shops = shops;
        this.availability = availability;
        this.reviews = reviews;
    }

    @Transactional(readOnly = true)
    public List<ShopSearchResult> search(Criteria c) {
        boolean hasLocation = c.lat() != null && c.lng() != null;
        double radius = c.radiusKm() == null ? 10 : Math.min(c.radiusKm(), 200);

        List<Shop> candidates;
        if (hasLocation) {
            double dLat = Math.toDegrees(radius / EARTH_RADIUS_KM);
            double dLng = Math.toDegrees(radius / EARTH_RADIUS_KM / Math.cos(Math.toRadians(c.lat())));
            candidates = shops.findActiveInBox(c.lat() - dLat, c.lat() + dLat, c.lng() - dLng, c.lng() + dLng);
        } else {
            candidates = shops.findByActiveTrueAndOwnerVerificationStatus(VerificationStatus.APPROVED);
        }
        Map<Long, Rating> ratings = reviews.ratingsFor(candidates.stream().map(Shop::getId).toList());

        Comparator<ShopSearchResult> order = switch (c.sort() == null ? Sort.RECOMMENDED : c.sort()) {
            case PRICE -> Comparator.comparing(ShopSearchResult::fromPrice);
            case DISTANCE -> Comparator.comparing(ShopSearchResult::distanceKm,
                    Comparator.nullsLast(Comparator.naturalOrder()));
            case RECOMMENDED -> Comparator.comparing((ShopSearchResult r) -> !r.sponsored())
                    .thenComparing(ShopSearchResult::distanceKm, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(ShopSearchResult::fromPrice);
            case RATING -> Comparator.comparingDouble(ShopSearchResult::averageRating).reversed()
                    .thenComparing(Comparator.comparingInt(ShopSearchResult::reviewCount).reversed());
        };

        return candidates.stream()
                .filter(Shop::isListed) // hidden by an admin, or the owner is banned
                .filter(s -> c.city() == null || c.city().isBlank() || c.city().equalsIgnoreCase(s.getCity()))
                .filter(s -> c.shopType() == null || s.getShopType() == c.shopType() || s.getShopType() == ShopType.UNISEX)
                .filter(s -> !c.homeService() || s.isHomeServiceAvailable())
                .map(s -> toResult(s, c, hasLocation, radius, ratings))
                .filter(Objects::nonNull)
                .sorted(order)
                .skip((long) Math.max(0, c.page()) * c.size())
                .limit(c.size())
                .toList();
    }

    @Transactional(readOnly = true)
    public List<ShopSearchResult> featured(Double lat, Double lng, int limit) {
        boolean hasLocation = lat != null && lng != null;
        var criteria = new Criteria(lat, lng, null, null, null, null, null, null, false, null, false,
                Sort.DISTANCE, 0, limit);
        List<Shop> featured = shops.findByActiveTrueAndFeaturedTrueAndOwnerVerificationStatus(VerificationStatus.APPROVED);
        Map<Long, Rating> ratings = reviews.ratingsFor(featured.stream().map(Shop::getId).toList());
        return featured.stream()
                .filter(Shop::isListed)
                .map(s -> toResult(s, criteria, hasLocation, Double.MAX_VALUE, ratings))
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(ShopSearchResult::distanceKm, Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(limit)
                .toList();
    }

    /** Returns null when the shop doesn't match the filters. */
    private ShopSearchResult toResult(Shop s, Criteria c, boolean hasLocation, double radius,
                                      Map<Long, Rating> ratings) {
        Double distance = null;
        if (hasLocation) {
            distance = haversineKm(c.lat(), c.lng(), s.getLatitude(), s.getLongitude());
            if (distance > radius) return null;
            if (c.homeService() && distance > s.getHomeServiceRadiusKm()) return null;
        }

        List<ServiceOffering> matching = s.getServices().stream()
                .filter(ServiceOffering::isActive)
                .filter(o -> c.category() == null || o.getCategory() == c.category())
                // Browsing "Men": a unisex shop only shows its men's and unisex services (and vice versa)
                .filter(o -> c.shopType() == null || o.getCategory().allowedIn(c.shopType()))
                .filter(o -> c.minPrice() == null || o.getPrice().compareTo(c.minPrice()) >= 0)
                .filter(o -> c.maxPrice() == null || o.getPrice().compareTo(c.maxPrice()) <= 0)
                .filter(o -> !c.homeService() || o.isAvailableAtHome())
                .sorted(Comparator.comparing(ServiceOffering::getPrice))
                .toList();
        if (matching.isEmpty()) return null;

        LocalDateTime nextFree = null;
        if (c.date() != null) {
            int duration = matching.getFirst().getDurationMinutes();
            nextFree = availability.freeSlots(s, c.date(), duration).stream()
                    .map(Slot::start).findFirst().orElse(null);
            if (c.onlyAvailable() && nextFree == null) return null;
        }

        Rating rating = ratings.getOrDefault(s.getId(), Rating.NONE);
        return new ShopSearchResult(s.getId(), s.getName(), s.getShopType(), s.getLogoUrl(), s.getAddress(),
                s.getCity(), s.getLatitude(), s.getLongitude(),
                distance == null ? null : Math.round(distance * 100) / 100.0,
                s.isHomeServiceAvailable(), matching.getFirst().getPrice(),
                matching.stream().map(ServiceResponse::of).toList(), nextFree, s.isFeatured(),
                rating.average(), rating.count());
    }

    static double haversineKm(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(a));
    }
}
