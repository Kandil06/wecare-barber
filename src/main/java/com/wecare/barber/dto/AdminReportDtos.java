package com.wecare.barber.dto;

import com.wecare.barber.domain.*;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Bodies for the admin-only reports and barber contracts (/api/admin/reports, bookings, payments, contracts). */
public final class AdminReportDtos {

    private AdminReportDtos() {
    }

    // ---------- Summary ----------

    /**
     * Platform numbers for [from, to] (whole days in the market's time zone, both included).
     * Bookings are counted by their start time, deposits by when they were paid, contract revenue by when it was paid.
     */
    public record SummaryResponse(
            LocalDate from,
            LocalDate to,
            String currency,
            /** Accounts that aren't deleted, by role (every role is listed, 0 if none). */
            Map<Role, Long> usersByRole,
            long totalUsers,
            long totalShops,
            /** Shops customers can find: switched on, owner's ID approved, owner not banned. */
            long listedShops,
            /** Every status is listed, 0 if none. */
            Map<BookingStatus, Long> bookingsByStatus,
            long totalBookings,
            long noShows,
            Deposits deposits,
            Contracts contracts) {
    }

    /** Count and EGP sum for one kind of deposit. */
    public record Money(long count, BigDecimal amount) {
        public static final Money ZERO = new Money(0, BigDecimal.ZERO);
    }

    /**
     * Deposits paid in the range. {@code collected} is all of them; it splits into {@code paid} (still held, the
     * booking is open or done), {@code refunded} (returned to the customer) and {@code forfeited} (kept by the shop).
     */
    public record Deposits(Money collected, Money paid, Money refunded, Money forfeited) {
    }

    /** {@code active} and {@code expiringSoon} are as of today; revenue is contract money received in the range. */
    public record Contracts(long active, long expiringSoon, int expiringWithinDays, long paidInRange, BigDecimal revenueInRange) {
    }

    // ---------- Lists ----------

    /** One page of a list, newest first. {@code page} counts from 0. */
    public record PageResponse<T>(List<T> items, int page, int size, long totalItems, int totalPages) {
    }

    public record AdminBookingRow(
            Long id,
            Long shopId,
            String shopName,
            String customerName,
            String customerEmail,
            LocalDateTime startTime,
            BigDecimal totalPrice,
            BookingStatus status,
            DepositStatus depositStatus,
            BigDecimal depositAmount,
            Instant createdAt) {

        public static AdminBookingRow of(Booking b) {
            return new AdminBookingRow(b.getId(), b.getShop().getId(), b.getShop().getName(),
                    b.getCustomer().getFullName(), b.getCustomer().getEmail(), b.getStartTime(), b.getTotalPrice(),
                    b.getStatus(), b.getDepositStatus(), b.getDepositAmount(), b.getCreatedAt());
        }
    }

    /** An old booking fee, from before payments were removed. PAID on a CANCELLED booking = refund it by hand. */
    public record PaymentRow(
            Long bookingId,
            String shopName,
            String customerName,
            String customerEmail,
            String paymentReference,
            PaymentMethod paymentMethod,
            BigDecimal amount,
            DepositStatus depositStatus,
            Instant paidAt,
            BookingStatus bookingStatus,
            LocalDateTime startTime) {

        public static PaymentRow of(Booking b) {
            return new PaymentRow(b.getId(), b.getShop().getName(), b.getCustomer().getFullName(),
                    b.getCustomer().getEmail(), b.getPaymentReference(), b.getPaymentMethod(), b.getDepositAmount(),
                    b.getDepositStatus(), b.getDepositPaidAt(), b.getStatus(), b.getStartTime());
        }
    }

    // ---------- Contracts ----------

    public record ContractRequest(
            @NotNull Long ownerId,
            /** Optional; must be one of the owner's shops. */
            Long shopId,
            @NotNull @DecimalMin(value = "0", message = "must be 0 or more") @Digits(integer = 10, fraction = 2) BigDecimal feeEgp,
            @NotNull LocalDate startDate,
            @NotNull LocalDate endDate,
            @Size(max = 500) String paymentNote,
            @Size(max = 2000) String notes) {
    }

    public record MarkPaidRequest(@Size(max = 500) String paymentNote) {
    }

    /** UPCOMING: not started yet; EXPIRING: running and ends within the warning window; EXPIRED: ended. */
    public enum ContractState { UPCOMING, ACTIVE, EXPIRING, EXPIRED }

    public record ContractResponse(
            Long id,
            Long ownerId,
            String ownerName,
            String ownerEmail,
            Long shopId,
            String shopName,
            BigDecimal feeEgp,
            LocalDate startDate,
            LocalDate endDate,
            boolean paid,
            Instant paidAt,
            String paymentNote,
            String notes,
            /** Days from today to the end date: 0 on the last day, negative once expired. */
            long daysLeft,
            ContractState state,
            Instant createdAt) {
    }

    /** A shop owner to pick in the contract form, with their shops. */
    public record ContractOwnerOption(Long id, String fullName, String email, List<ShopOption> shops) {
    }

    public record ShopOption(Long id, String name) {
    }
}
