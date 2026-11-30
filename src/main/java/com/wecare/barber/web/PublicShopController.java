package com.wecare.barber.web;

import com.wecare.barber.domain.ServiceCategory;
import com.wecare.barber.domain.ShopType;
import com.wecare.barber.dto.Dtos.*;
import com.wecare.barber.service.BookingService;
import com.wecare.barber.service.ContactService;
import com.wecare.barber.service.SearchService;
import com.wecare.barber.service.SearchService.Criteria;
import com.wecare.barber.service.SearchService.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** Browsing without an account: search, shop page, free slots. */
@RestController
@RequestMapping("/api/shops")
public class PublicShopController {

    private final SearchService search;
    private final BookingService bookings;
    private final ContactService contacts;

    public PublicShopController(SearchService search, BookingService bookings, ContactService contacts) {
        this.contacts = contacts;
        this.search = search;
        this.bookings = bookings;
    }

    /**
     * Example: /api/shops/search?lat=30.04&lng=31.23&radiusKm=5&category=HAIRCUT&maxPrice=200
     * &date=2026-11-01&onlyAvailable=true&sort=PRICE
     */
    @GetMapping("/search")
    public List<ShopSearchResult> search(
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lng,
            @RequestParam(required = false) Double radiusKm,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) ServiceCategory category,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(required = false) ShopType shopType,
            @RequestParam(defaultValue = "false") boolean homeService,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(defaultValue = "false") boolean onlyAvailable,
            @RequestParam(defaultValue = "RECOMMENDED") Sort sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return search.search(new Criteria(lat, lng, radiusKm, city, category, minPrice, maxPrice, shopType,
                homeService, date, onlyAvailable, sort, page, Math.clamp(size, 1, 100)));
    }

    /** Sponsored shops for the home-screen ad carousel. */
    @GetMapping("/featured")
    public List<ShopSearchResult> featured(@RequestParam(required = false) Double lat,
                                           @RequestParam(required = false) Double lng,
                                           @RequestParam(defaultValue = "10") int limit) {
        return search.featured(lat, lng, Math.clamp(limit, 1, 50));
    }

    @GetMapping("/{shopId}")
    public ShopResponse shop(@PathVariable Long shopId) {
        return bookings.shopDetails(shopId);
    }

    /** Public reviews, newest first. Customers add one per completed booking via /api/bookings/{id}/review. */
    @GetMapping("/{shopId}/reviews")
    public List<ReviewResponse> reviews(@PathVariable Long shopId) {
        return bookings.reviews(shopId);
    }

    /** Flag an offensive or fake review for the admin (needs login: only GETs here are public). */
    @PostMapping("/reviews/{reviewId}/report")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reportReview(@PathVariable Long reviewId) {
        bookings.reportReview(reviewId);
    }

    /**
     * WhatsApp and call links with a ready-made message:
     * /api/shops/1/contact?lang=ar&serviceIds=3,5&start=2026-12-01T10:00:00
     * The services and start time are optional. The links are null when the shop has no valid mobile number.
     */
    @GetMapping("/{shopId}/contact")
    public ContactResponse contact(@PathVariable Long shopId,
                                   @RequestParam(required = false) List<Long> serviceIds,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime start,
                                   @RequestParam(defaultValue = "en") String lang) {
        return contacts.forShop(shopId, serviceIds, start, lang);
    }

    /** Free time slots: /api/shops/1/slots?date=2026-11-01&serviceIds=3,5 */
    @GetMapping("/{shopId}/slots")
    public SlotsResponse slots(@PathVariable Long shopId,
                               @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                               @RequestParam List<Long> serviceIds,
                               @RequestParam(defaultValue = "false") boolean atHome) {
        return bookings.slots(shopId, date, serviceIds, atHome);
    }
}
