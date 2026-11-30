package com.wecare.barber.web;

import com.wecare.barber.dto.Dtos.*;
import com.wecare.barber.security.AuthUser;
import com.wecare.barber.service.BookingService;
import com.wecare.barber.service.ContactService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Customer bookings (requires login). */
@RestController
@RequestMapping("/api/bookings")
public class BookingController {

    private final BookingService bookings;
    private final ContactService contacts;

    public BookingController(BookingService bookings, ContactService contacts) {
        this.contacts = contacts;
        this.bookings = bookings;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BookingResponse create(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody CreateBookingRequest req) {
        return bookings.create(me, req);
    }

    @GetMapping("/mine")
    public List<BookingResponse> mine(@AuthenticationPrincipal AuthUser me) {
        return bookings.mine(me);
    }

    @PostMapping("/{bookingId}/cancel")
    public BookingResponse cancel(@AuthenticationPrincipal AuthUser me, @PathVariable Long bookingId) {
        return bookings.cancel(me, bookingId);
    }

    /** Move the booking to another free time (max twice, only inside the free-cancellation window). */
    @PostMapping("/{bookingId}/reschedule")
    public BookingResponse reschedule(@AuthenticationPrincipal AuthUser me, @PathVariable Long bookingId,
                                      @Valid @RequestBody RescheduleBookingRequest req) {
        return bookings.reschedule(me, bookingId, req.startTime());
    }

    /** WhatsApp and call links to the booking's shop, with a ready-made message. lang = en | ar */
    @GetMapping("/{bookingId}/contact")
    public ContactResponse contact(@AuthenticationPrincipal AuthUser me, @PathVariable Long bookingId,
                                   @RequestParam(defaultValue = "en") String lang) {
        return contacts.forBooking(me, bookingId, lang);
    }

    /** Rate a completed booking (1-5 stars, optional comment). */
    @PostMapping("/{bookingId}/review")
    @ResponseStatus(HttpStatus.CREATED)
    public ReviewResponse review(@AuthenticationPrincipal AuthUser me, @PathVariable Long bookingId,
                                 @Valid @RequestBody ReviewRequest req) {
        return bookings.addReview(me, bookingId, req);
    }
}
