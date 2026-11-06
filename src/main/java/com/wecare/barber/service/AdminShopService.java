package com.wecare.barber.service;

import com.wecare.barber.domain.Shop;
import com.wecare.barber.dto.Dtos.AdminShopRow;
import com.wecare.barber.repo.BookingRepository;
import com.wecare.barber.repo.ReviewRepository;
import com.wecare.barber.repo.ShopRepository;
import com.wecare.barber.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The admin Shops tab: every shop (listed or not) with its owner, rating and booking count, and hiding a single
 * shop from customers without banning its owner. Admins and moderators can hide; only admins set "featured".
 */
@Service
public class AdminShopService {

    /** One page is plenty while the platform is small; search narrows it. */
    static final int MAX_ROWS = 200;

    private final ShopRepository shops;
    private final ReviewRepository reviews;
    private final BookingRepository bookings;
    private final Clock clock;

    public AdminShopService(ShopRepository shops, ReviewRepository reviews, BookingRepository bookings, Clock clock) {
        this.shops = shops;
        this.reviews = reviews;
        this.bookings = bookings;
        this.clock = clock;
    }

    /** filter: ALL (default), HIDDEN (by an admin), FEATURED, NOT_LISTED (customers can't see it for any reason). */
    @Transactional(readOnly = true)
    public List<AdminShopRow> list(String q, String filter) {
        String needle = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        String f = filter == null ? "ALL" : filter.toUpperCase(Locale.ROOT);
        List<Shop> found = shops.findAll().stream()
                .filter(s -> needle.isEmpty() || matches(s, needle))
                .filter(s -> switch (f) {
                    case "HIDDEN" -> s.getHiddenAt() != null;
                    case "FEATURED" -> s.isFeatured();
                    case "NOT_LISTED" -> !s.isListed();
                    default -> true;
                })
                .sorted(Comparator.comparing((Shop s) -> s.getName().toLowerCase(Locale.ROOT)).thenComparing(Shop::getId))
                .limit(MAX_ROWS)
                .toList();
        List<Long> ids = found.stream().map(Shop::getId).toList();
        var ratings = reviews.ratingsFor(ids);
        Map<Long, Long> counts = new HashMap<>();
        if (!ids.isEmpty()) {
            for (Object[] row : bookings.countByShop(ids)) counts.put((Long) row[0], ((Number) row[1]).longValue());
        }
        return found.stream().map(s -> {
            var r = ratings.getOrDefault(s.getId(), ReviewRepository.Rating.NONE);
            return AdminShopRow.of(s, r.average(), r.count(), counts.getOrDefault(s.getId(), 0L));
        }).toList();
    }

    @Transactional
    public AdminShopRow hide(Long shopId, String reason) {
        if (reason == null || reason.isBlank()) throw ApiException.badRequest("Give a reason for hiding the shop");
        Shop s = shops.findById(shopId).orElseThrow(() -> ApiException.notFound("Shop"));
        s.setHiddenAt(Instant.now(clock));
        s.setHiddenReason(reason.trim().length() > 500 ? reason.trim().substring(0, 500) : reason.trim());
        s.setFeatured(false); // a hidden shop can't stay in the sponsored carousel
        return row(s);
    }

    @Transactional
    public AdminShopRow unhide(Long shopId) {
        Shop s = shops.findById(shopId).orElseThrow(() -> ApiException.notFound("Shop"));
        s.setHiddenAt(null);
        s.setHiddenReason(null);
        return row(s);
    }

    private AdminShopRow row(Shop s) {
        var r = reviews.ratingsFor(List.of(s.getId())).getOrDefault(s.getId(), ReviewRepository.Rating.NONE);
        long n = bookings.countByShop(List.of(s.getId())).stream().findFirst().map(x -> ((Number) x[1]).longValue()).orElse(0L);
        return AdminShopRow.of(s, r.average(), r.count(), n);
    }

    private static boolean matches(Shop s, String needle) {
        return contains(s.getName(), needle) || contains(s.getCity(), needle) || contains(s.getAddress(), needle)
                || contains(s.getPhone(), needle) || contains(s.getOwner().getFullName(), needle)
                || contains(s.getOwner().getEmail(), needle) || String.valueOf(s.getId()).equals(needle);
    }

    private static boolean contains(String v, String needle) {
        return v != null && v.toLowerCase(Locale.ROOT).contains(needle);
    }
}
