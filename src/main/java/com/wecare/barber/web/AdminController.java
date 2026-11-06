package com.wecare.barber.web;

import com.wecare.barber.domain.IdDocument;
import com.wecare.barber.domain.Role;
import com.wecare.barber.domain.VerificationStatus;
import com.wecare.barber.dto.Dtos.AccountResponse;
import com.wecare.barber.dto.Dtos.BanRequest;
import com.wecare.barber.dto.Dtos.RejectRequest;
import com.wecare.barber.dto.Dtos.ReportedReviewResponse;
import com.wecare.barber.dto.Dtos.ShopResponse;
import com.wecare.barber.dto.Dtos.VerificationResponse;
import com.wecare.barber.repo.ShopRepository;
import com.wecare.barber.security.AuthUser;
import com.wecare.barber.service.BookingService;
import com.wecare.barber.service.ModerationService;
import com.wecare.barber.service.VerificationService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Platform admin and moderators. Admins and moderators both review shop owners' IDs, handle reported reviews,
 * and search, ban and unban accounts. Admin only: paid promotion and changing roles (promoting moderators).
 * SecurityConfig enforces which paths a moderator may use.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final ShopRepository shops;
    private final VerificationService verification;
    private final BookingService bookings;
    private final ModerationService moderation;

    public AdminController(ShopRepository shops, VerificationService verification, BookingService bookings,
                           ModerationService moderation) {
        this.shops = shops;
        this.verification = verification;
        this.bookings = bookings;
        this.moderation = moderation;
    }

    @PatchMapping("/shops/{shopId}/featured")
    @Transactional
    public ShopResponse setFeatured(@PathVariable Long shopId, @RequestParam boolean value) {
        var shop = shops.findById(shopId).orElseThrow(() -> ApiException.notFound("Shop"));
        if (value && shop.getHiddenAt() != null) {
            throw ApiException.badRequest("This shop is hidden. Unhide it before featuring it");
        }
        shop.setFeatured(value);
        return ShopResponse.of(shop, true);
    }

    /** Oldest first, so the queue is worked in order. */
    @GetMapping("/verifications")
    public List<VerificationResponse> verifications(@RequestParam(defaultValue = "PENDING") VerificationStatus status) {
        return verification.list(status);
    }

    /** The ID photo or PDF. Never cached: it's personal data. */
    @GetMapping("/verifications/{id}/documents/{side}")
    public ResponseEntity<byte[]> document(@PathVariable Long id, @PathVariable IdDocument.Side side) {
        IdDocument d = verification.document(id, side);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(d.getContentType()))
                .cacheControl(CacheControl.noStore())
                .body(d.getData());
    }

    /** Reviews users reported, oldest report first. */
    @GetMapping("/reviews/reported")
    public List<ReportedReviewResponse> reportedReviews() {
        return bookings.reportedReviews();
    }

    /** hide=true removes the review from the shop; hide=false keeps it and clears the report. */
    @PostMapping("/reviews/{id}/moderate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void moderateReview(@PathVariable Long id, @RequestParam boolean hide) {
        bookings.moderateReview(id, hide);
    }

    @PostMapping("/verifications/{id}/approve")
    public VerificationResponse approve(@AuthenticationPrincipal AuthUser me, @PathVariable Long id) {
        return verification.approve(me, id);
    }

    @PostMapping("/verifications/{id}/reject")
    public VerificationResponse reject(@AuthenticationPrincipal AuthUser me, @PathVariable Long id,
                                       @Valid @RequestBody RejectRequest req) {
        return verification.reject(me, id, req.reason());
    }

    /** Up to 50 accounts matching q (newest first), or with banned=true only banned accounts. */
    @GetMapping("/users")
    public List<AccountResponse> accounts(@RequestParam(required = false) String q,
                                          @RequestParam(defaultValue = "false") boolean banned) {
        return moderation.listAccounts(q, banned);
    }

    @PostMapping("/users/{id}/ban")
    public AccountResponse ban(@AuthenticationPrincipal AuthUser me, @PathVariable Long id,
                               @Valid @RequestBody BanRequest req) {
        return moderation.ban(me, id, req.reason());
    }

    @PostMapping("/users/{id}/unban")
    public AccountResponse unban(@AuthenticationPrincipal AuthUser me, @PathVariable Long id) {
        return moderation.unban(me, id);
    }

    /** Admin only: switches an account between CUSTOMER and MODERATOR. */
    @PatchMapping("/users/{id}/role")
    public AccountResponse setRole(@AuthenticationPrincipal AuthUser me, @PathVariable Long id,
                                   @RequestParam Role role) {
        return moderation.setRole(me, id, role);
    }
}
