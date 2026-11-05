package com.wecare.barber.web;

import com.wecare.barber.dto.Dtos.*;
import com.wecare.barber.security.AuthUser;
import com.wecare.barber.service.BookingService;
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

    public BookingController(BookingService bookings) {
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

    /** Pay the deposit after the barber confirms. method = APPLE_PAY | VISA | WALLET */
    @PostMapping("/{bookingId}/deposit")
    public BookingResponse payDeposit(@AuthenticationPrincipal AuthUser me, @PathVariable Long bookingId,
                                      @Valid @RequestBody PayDepositRequest req) {
        return bookings.payDeposit(me, bookingId, req.method());
    }

    /** Rate a completed booking (1-5 stars, optional comment). */
    @PostMapping("/{bookingId}/review")
    @ResponseStatus(HttpStatus.CREATED)
    public ReviewResponse review(@AuthenticationPrincipal AuthUser me, @PathVariable Long bookingId,
                                 @Valid @RequestBody ReviewRequest req) {
        return bookings.addReview(me, bookingId, req);
    }
}
