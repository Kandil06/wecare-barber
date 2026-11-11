package com.wecare.barber.dto;

import com.wecare.barber.domain.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/** Request / response bodies for the REST API. */
public final class Dtos {

    private Dtos() {
    }

    // ---------- Auth ----------

    public record RegisterRequest(
            @NotBlank @Email String email,
            @NotBlank @Size(min = 8, max = 100) String password,
            @NotBlank String fullName,
            /** Letters, digits, dot and underscore; must contain a letter so it can't be mistaken for a phone. */
            @Pattern(regexp = "^(?=.*[A-Za-z])[A-Za-z0-9._]{3,30}$",
                    message = "3-30 letters, digits, dots or underscores, with at least one letter") String username,
            String phone,
            /** CUSTOMER (default). Shop owners sign up with /api/auth/register/owner, which also takes their ID. */
            Role role,
            /** Shop owners: where they work. City and address are required for them; the rest is optional. */
            @Size(max = 80) String city,
            @Size(max = 80) String area,
            @Size(max = 300) String address,
            @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @DecimalMin("-180") @DecimalMax("180") Double longitude) {

        public RegisterRequest(String email, String password, String fullName, String username, String phone, Role role) {
            this(email, password, fullName, username, phone, role, null, null, null, null, null);
        }
    }

    /**
     * Barber / salon owner sign-up, sent as a multipart form: the account details, where they work, and their ID
     * (number, front photo or PDF, optional back). The account is only created after the emailed code, and it can't
     * use the owner dashboard until a moderator or admin approves the ID.
     */
    public record OwnerRegisterForm(
            @NotBlank @Email String email,
            @NotBlank @Size(min = 8, max = 100) String password,
            @NotBlank String fullName,
            @Pattern(regexp = "^(?=.*[A-Za-z])[A-Za-z0-9._]{3,30}$",
                    message = "3-30 letters, digits, dots or underscores, with at least one letter") String username,
            String phone,
            @NotBlank @Size(max = 80) String city,
            @Size(max = 80) String area,
            @NotBlank @Size(max = 300) String address,
            @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @DecimalMin("-180") @DecimalMax("180") Double longitude,
            String idNumber,
            org.springframework.web.multipart.MultipartFile front,
            org.springframework.web.multipart.MultipartFile back) {

        public RegisterRequest account() {
            return new RegisterRequest(email, password, fullName, username, phone, Role.SHOP_OWNER,
                    city, area, address, latitude, longitude);
        }
    }

    /** A shop owner's location as given at sign-up. */
    public record LocationResponse(String city, String area, String address, Double latitude, Double longitude) {
        public static LocationResponse of(OwnerLocation l) {
            return l == null ? null : new LocationResponse(l.getCity(), l.getArea(), l.getAddress(), l.getLatitude(), l.getLongitude());
        }
    }

    /**
     * {@code identifier} is an email, username or phone number. {@code email} is kept for older app versions.
     * {@code deviceToken} is what the app stored after "trust this device"; that device then skips the email code.
     */
    public record LoginRequest(String identifier, String email, @NotBlank String password, String deviceToken) {
        public String resolvedIdentifier() {
            return (identifier != null && !identifier.isBlank()) ? identifier : email;
        }
    }

    /**
     * Normal login: token + user. When the account needs an emailed code, token and user are null and
     * twoFactorRequired is true: the app then shows the code screen using challengeId and emailHint.
     * deviceToken is only set after a successful code entry with trustDevice = true.
     */
    public record AuthResponse(String token, UserResponse user, boolean twoFactorRequired, String challengeId,
                               String emailHint, String deviceToken) {
        public AuthResponse(String token, UserResponse user) {
            this(token, user, false, null, null, null);
        }

        public static AuthResponse codeSent(String challengeId, String emailHint) {
            return new AuthResponse(null, null, true, challengeId, emailHint, null);
        }

        public AuthResponse withDeviceToken(String deviceToken) {
            return new AuthResponse(token, user, false, null, null, deviceToken);
        }
    }

    public record VerifyLoginRequest(@NotBlank String challengeId, @NotBlank String code, boolean trustDevice) {
    }

    public record ResendCodeRequest(@NotBlank String challengeId) {
    }

    /** Step 1 of "forgot password": the answer is the same whether or not the address has an account. */
    public record ForgotPasswordRequest(@NotBlank @Email String email) {
    }

    /** Step 2 of "forgot password": the emailed code and the new password; logs the user in on success. */
    public record ResetPasswordRequest(@NotBlank String challengeId, @NotBlank String code,
                                       @NotBlank @Size(min = 8, max = 100) String newPassword,
                                       boolean trustDevice) {
    }

    /** The password is asked again so a borrowed, unlocked phone can't delete the account. */
    public record DeleteAccountRequest(@NotBlank String password) {
    }

    public record ChangePasswordRequest(@NotBlank String currentPassword,
                                        @NotBlank @Size(min = 8, max = 100) String newPassword) {
    }

    // ---------- ID verification ----------

    /** {@code documents} lists the uploaded sides (FRONT, BACK); fetch each from the admin document endpoint. */
    public record VerificationResponse(Long id, Long userId, String fullName, String email, String phone,
                                       String idNumber, VerificationStatus status, String rejectionReason,
                                       Instant submittedAt, Instant reviewedAt, List<String> shopNames,
                                       List<IdDocument.Side> documents, LocationResponse location) {
    }

    /** What an owner sees about their own check. */
    public record MyVerificationResponse(VerificationStatus status, String rejectionReason, Instant submittedAt) {
    }

    public record RejectRequest(@NotBlank @Size(max = 500) String reason) {
    }

    /** verificationStatus and location are only set for shop owners (the app sends an unapproved owner to the ID screen). */
    public record UserResponse(Long id, String email, String username, String fullName, String phone, Role role,
                               VerificationStatus verificationStatus, LocationResponse location) {
        public static UserResponse of(User u) {
            boolean owner = u.getRole() == Role.SHOP_OWNER;
            return new UserResponse(u.getId(), u.getEmail(), u.getUsername(), u.getFullName(), u.getPhone(), u.getRole(),
                    owner ? u.getVerificationStatus() : null, owner ? LocationResponse.of(u.getLocation()) : null);
        }
    }

    // ---------- Shop management ----------

    public record ShopRequest(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 2000) String description,
            ShopType shopType,
            String phone,
            String logoUrl,
            String address,
            String city,
            /** IANA zone such as "Africa/Cairo"; defaults to app.region.time-zone. */
            String timeZone,
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude,
            @Min(1) @Max(50) Integer chairs,
            @Min(5) @Max(120) Integer slotIntervalMinutes,
            Boolean homeServiceAvailable,
            @DecimalMin("0") BigDecimal homeServiceFee,
            @DecimalMin("0") Double homeServiceRadiusKm) {
    }

    public record WorkingHoursRequest(
            @NotNull DayOfWeek dayOfWeek,
            LocalTime openTime,
            LocalTime closeTime,
            boolean closed) {
    }

    public record WorkingHoursList(@NotNull @Valid List<WorkingHoursRequest> days) {
    }

    public record ServiceRequest(
            @NotNull ServiceCategory category,
            @NotBlank @Size(max = 120) String name,
            @Size(max = 1000) String description,
            @NotNull @DecimalMin("0") BigDecimal price,
            /** Expected duration chosen by the shop. */
            @NotNull @Min(5) @Max(600) Integer durationMinutes,
            Boolean availableAtHome) {
    }

    public record BookingStatusRequest(@NotNull BookingStatus status) {
    }

    // ---------- Public views ----------

    public record ServiceResponse(Long id, ServiceCategory category, String categoryName, String name,
                                  String description, BigDecimal price, int durationMinutes,
                                  boolean availableAtHome, boolean active) {
        public static ServiceResponse of(ServiceOffering s) {
            return new ServiceResponse(s.getId(), s.getCategory(), s.getCategory().getDisplayName(), s.getName(),
                    s.getDescription(), s.getPrice(), s.getDurationMinutes(), s.isAvailableAtHome(), s.isActive());
        }
    }

    public record WorkingHoursResponse(DayOfWeek dayOfWeek, LocalTime openTime, LocalTime closeTime, boolean closed) {
        public static WorkingHoursResponse of(WorkingHours w) {
            return new WorkingHoursResponse(w.getDayOfWeek(), w.getOpenTime(), w.getCloseTime(), w.isClosed());
        }
    }

    public record ShopResponse(Long id, String name, String description, ShopType shopType, String phone,
                               String logoUrl, String address, String city, String timeZone,
                               double latitude, double longitude, int chairs, int slotIntervalMinutes,
                               boolean homeServiceAvailable, BigDecimal homeServiceFee, double homeServiceRadiusKm,
                               boolean featured, boolean active,
                               double averageRating, int reviewCount,
                               List<WorkingHoursResponse> workingHours, List<ServiceResponse> services) {
        public static ShopResponse of(Shop s, boolean includeInactiveServices) {
            return of(s, includeInactiveServices, 0.0, 0);
        }

        public static ShopResponse of(Shop s, boolean includeInactiveServices, double averageRating, int reviewCount) {
            return new ShopResponse(s.getId(), s.getName(), s.getDescription(), s.getShopType(), s.getPhone(),
                    s.getLogoUrl(), s.getAddress(), s.getCity(), s.getTimeZone(), s.getLatitude(), s.getLongitude(),
                    s.getChairs(), s.getSlotIntervalMinutes(), s.isHomeServiceAvailable(), s.getHomeServiceFee(),
                    s.getHomeServiceRadiusKm(), s.isFeatured(), s.isActive(),
                    averageRating, reviewCount,
                    s.getWorkingHours().stream().map(WorkingHoursResponse::of).toList(),
                    s.getServices().stream()
                            .filter(o -> includeInactiveServices || o.isActive())
                            .map(ServiceResponse::of).toList());
        }
    }

    /** One row in search results. */
    public record ShopSearchResult(Long id, String name, ShopType shopType, String logoUrl, String address,
                                   String city, double latitude, double longitude, Double distanceKm,
                                   boolean homeServiceAvailable,
                                   /** Cheapest matching service price (respects category / budget filters). */
                                   BigDecimal fromPrice,
                                   List<ServiceResponse> matchingServices,
                                   /** Next free start time on the requested date (null if not requested / none). */
                                   LocalDateTime nextFreeSlot,
                                   /** Paid placement - the app should label it "Sponsored". */
                                   boolean sponsored,
                                   double averageRating, int reviewCount) {
    }

    public record Slot(LocalDateTime start, LocalDateTime end, int freeChairs) {
    }

    /** {@code bookingFee}: what the customer will pay online on top of {@code totalPrice} (0 when payments are off). */
    public record SlotsResponse(Long shopId, LocalDate date, int totalDurationMinutes, BigDecimal totalPrice,
                                BigDecimal bookingFee, List<Slot> slots) {
    }

    public record CategoryResponse(ServiceCategory code, String name, ShopType audience, boolean isPackage) {
        public static CategoryResponse of(ServiceCategory c) {
            return new CategoryResponse(c, c.getDisplayName(), c.getAudience(), c.isPackage());
        }
    }

    // ---------- Bookings ----------

    public record CreateBookingRequest(
            @NotNull Long shopId,
            @NotEmpty List<Long> serviceIds,
            @NotNull @Future LocalDateTime startTime,
            boolean atHome,
            String homeAddress,
            Double homeLatitude,
            Double homeLongitude,
            @Size(max = 1000) String notes) {
    }

    public record BookingResponse(Long id, Long shopId, String shopName, Long customerId, String customerName,
                                  String customerPhone, List<ServiceResponse> services, LocalDateTime startTime,
                                  LocalDateTime endTime, BigDecimal totalPrice, BookingStatus status, boolean atHome,
                                  String homeAddress, String notes,
                                  BigDecimal depositAmount, DepositStatus depositStatus, PaymentMethod paymentMethod,
                                  /** Cancel before this time (shop local time) to get the deposit back. */
                                  LocalDateTime freeCancellationUntil,
                                  /** Deposit kept by the shop after a late cancellation or no-show. */
                                  BigDecimal cancellationFee,
                                  /** The customer's star rating, or null if not reviewed yet. */
                                  Integer reviewRating,
                                  /** Only on a deposit payment with a hosted-checkout provider: open this page to pay. */
                                  String checkoutUrl,
                                  /** The customer may still move this booking to another time. */
                                  boolean canReschedule) {
        public static BookingResponse of(Booking b, int freeCancellationHours) {
            return of(b, freeCancellationHours, false);
        }

        public static BookingResponse of(Booking b, int freeCancellationHours, boolean canReschedule) {
            return new BookingResponse(b.getId(), b.getShop().getId(), b.getShop().getName(),
                    b.getCustomer().getId(), b.getCustomer().getFullName(), b.getCustomer().getPhone(),
                    b.getServices().stream().map(ServiceResponse::of).toList(),
                    b.getStartTime(), b.getEndTime(), b.getTotalPrice(), b.getStatus(), b.isAtHome(),
                    b.getHomeAddress(), b.getNotes(),
                    b.getDepositAmount(), b.getDepositStatus(), b.getPaymentMethod(),
                    b.getStartTime() == null ? null : b.getStartTime().minusHours(freeCancellationHours),
                    b.getCancellationFee(),
                    b.getReview() == null ? null : b.getReview().getRating(), null, canReschedule);
        }

        public BookingResponse withCheckoutUrl(String url) {
            return new BookingResponse(id, shopId, shopName, customerId, customerName, customerPhone, services,
                    startTime, endTime, totalPrice, status, atHome, homeAddress, notes, depositAmount, depositStatus,
                    paymentMethod, freeCancellationUntil, cancellationFee, reviewRating, url, canReschedule);
        }
    }

    /** Move a booking to a new start time (shop local time); services, duration and price stay the same. */
    public record RescheduleBookingRequest(@NotNull @Future LocalDateTime startTime) {
    }

    /** method may be left out only with a payment-link provider (the customer picks how to pay on its page). */
    public record PayDepositRequest(PaymentMethod method) {
    }

    public record ReviewRequest(@NotNull @Min(1) @Max(5) Integer rating, @Size(max = 2000) String comment) {
    }

    /** Only the reviewer's first name is shown publicly. */
    public record ReviewResponse(Long id, Long shopId, String customerName, int rating, String comment,
                                 Instant createdAt) {
        public static ReviewResponse of(Review r) {
            String name = r.getCustomer().getFullName().trim().split("\\s+", 2)[0];
            return new ReviewResponse(r.getId(), r.getShop().getId(), name, r.getRating(), r.getComment(),
                    r.getCreatedAt());
        }
    }

    /** What the admin sees in the moderation queue. */
    public record ReportedReviewResponse(Long id, Long shopId, String shopName, String customerName, int rating,
                                         String comment, Instant createdAt, Instant reportedAt) {
        public static ReportedReviewResponse of(Review r) {
            return new ReportedReviewResponse(r.getId(), r.getShop().getId(), r.getShop().getName(),
                    r.getCustomer().getFullName(), r.getRating(), r.getComment(), r.getCreatedAt(), r.getReportedAt());
        }
    }

    // ---------- Account moderation ----------

    public record AccountResponse(Long id, String email, String username, String fullName, String phone, Role role,
                                  VerificationStatus verificationStatus, Instant createdAt, Instant bannedAt,
                                  String banReason) {
        public static AccountResponse of(User u) {
            return new AccountResponse(u.getId(), u.getEmail(), u.getUsername(), u.getFullName(), u.getPhone(),
                    u.getRole(), u.getVerificationStatus(), u.getCreatedAt(), u.getBannedAt(), u.getBanReason());
        }
    }

    public record BanRequest(@NotBlank @Size(min = 3, max = 500) String reason) {
    }

    public record HideShopRequest(@NotBlank @Size(min = 3, max = 500) String reason) {
    }

    /** A row in the admin Shops tab. {@code listed}: customers can see it right now. */
    public record AdminShopRow(Long id, String name, String city, String address, String phone, ShopType shopType,
                               Long ownerId, String ownerName, String ownerEmail,
                               com.wecare.barber.domain.VerificationStatus ownerVerification, boolean ownerBanned,
                               boolean active, java.time.Instant hiddenAt, String hiddenReason, boolean featured,
                               boolean listed, double averageRating, int reviewCount, long bookings) {
        public static AdminShopRow of(com.wecare.barber.domain.Shop s, double avg, int reviews, long bookings) {
            var o = s.getOwner();
            return new AdminShopRow(s.getId(), s.getName(), s.getCity(), s.getAddress(), s.getPhone(), s.getShopType(),
                    o.getId(), o.getFullName(), o.getEmail(), o.getVerificationStatus(), o.isBanned(),
                    s.isActive(), s.getHiddenAt(), s.getHiddenReason(), s.isFeatured(), s.isListed(),
                    avg, reviews, bookings);
        }
    }

    // ---------- Notifications ----------

    public record NotificationResponse(Long id, NotificationType type, Long bookingId, String shopName,
                                       LocalDateTime bookingStart, BigDecimal amount, String note, boolean read,
                                       Instant createdAt) {
        public static NotificationResponse of(Notification n) {
            Booking b = n.getBooking();
            return new NotificationResponse(n.getId(), n.getType(), b == null ? null : b.getId(),
                    b == null ? null : b.getShop().getName(), b == null ? null : b.getStartTime(),
                    n.getAmount(), n.getNote(), n.isRead(), n.getCreatedAt());
        }
    }

    // ---------- Ads ----------

    /** Ad unit IDs the mobile apps load at startup, so they can be changed without an app-store release. */
    public record AdConfigResponse(boolean enabled, String androidBannerId, String androidInterstitialId,
                                   String iosBannerId, String iosInterstitialId, int interstitialEveryNSearches) {
    }
}
