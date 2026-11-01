package com.wecare.barber.web;

import com.wecare.barber.dto.Dtos.*;
import com.wecare.barber.security.AuthUser;
import com.wecare.barber.service.ShopManagementService;
import com.wecare.barber.service.VerificationService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.List;

/** Barber / salon owner endpoints. */
@RestController
@RequestMapping("/api/owner")
public class OwnerController {

    private final ShopManagementService shops;
    private final VerificationService verification;

    public OwnerController(ShopManagementService shops, VerificationService verification) {
        this.shops = shops;
        this.verification = verification;
    }

    @PostMapping("/shops")
    @ResponseStatus(HttpStatus.CREATED)
    public ShopResponse createShop(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody ShopRequest req) {
        return shops.createShop(me, req);
    }

    @GetMapping("/shops")
    public List<ShopResponse> myShops(@AuthenticationPrincipal AuthUser me) {
        return shops.myShops(me);
    }

    @PutMapping("/shops/{shopId}")
    public ShopResponse updateShop(@AuthenticationPrincipal AuthUser me, @PathVariable Long shopId,
                                   @Valid @RequestBody ShopRequest req) {
        return shops.updateShop(me, shopId, req);
    }

    /** Temporarily hide / show the shop in search. */
    @PatchMapping("/shops/{shopId}/active")
    public ShopResponse setActive(@AuthenticationPrincipal AuthUser me, @PathVariable Long shopId,
                                  @RequestParam boolean value) {
        return shops.setActive(me, shopId, value);
    }

    @PutMapping("/shops/{shopId}/working-hours")
    public ShopResponse workingHours(@AuthenticationPrincipal AuthUser me, @PathVariable Long shopId,
                                     @Valid @RequestBody WorkingHoursList req) {
        return shops.replaceWorkingHours(me, shopId, req);
    }

    @PostMapping("/shops/{shopId}/services")
    @ResponseStatus(HttpStatus.CREATED)
    public ServiceResponse addService(@AuthenticationPrincipal AuthUser me, @PathVariable Long shopId,
                                      @Valid @RequestBody ServiceRequest req) {
        return shops.addService(me, shopId, req);
    }

    @PutMapping("/shops/{shopId}/services/{serviceId}")
    public ServiceResponse updateService(@AuthenticationPrincipal AuthUser me, @PathVariable Long shopId,
                                         @PathVariable Long serviceId, @Valid @RequestBody ServiceRequest req) {
        return shops.updateService(me, shopId, serviceId, req);
    }

    @DeleteMapping("/shops/{shopId}/services/{serviceId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeService(@AuthenticationPrincipal AuthUser me, @PathVariable Long shopId,
                              @PathVariable Long serviceId) {
        shops.removeService(me, shopId, serviceId);
    }

    /** The shop's appointment book. Defaults to today only. */
    @GetMapping("/shops/{shopId}/bookings")
    public List<BookingResponse> bookings(@AuthenticationPrincipal AuthUser me, @PathVariable Long shopId,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        LocalDate start = from == null ? LocalDate.now() : from;
        return shops.shopBookings(me, shopId, start, to == null ? start : to);
    }

    /** Status of the owner's ID check. Their shops are hidden from customers until it's APPROVED. */
    @GetMapping("/verification")
    public MyVerificationResponse verification(@AuthenticationPrincipal AuthUser me) {
        return verification.mine(me);
    }

    /** Multipart form: idNumber, front (photo or PDF, required), back (optional). Max 5 MB each. */
    @PostMapping(value = "/verification", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public MyVerificationResponse submitVerification(@AuthenticationPrincipal AuthUser me,
                                                     @RequestParam String idNumber,
                                                     @RequestParam MultipartFile front,
                                                     @RequestParam(required = false) MultipartFile back) {
        return verification.submit(me, idNumber, front, back);
    }

    /** Confirm / complete / cancel / mark no-show. */
    @PatchMapping("/bookings/{bookingId}/status")
    public BookingResponse bookingStatus(@AuthenticationPrincipal AuthUser me, @PathVariable Long bookingId,
                                         @Valid @RequestBody BookingStatusRequest req) {
        return shops.updateBookingStatus(me, bookingId, req.status());
    }
}
