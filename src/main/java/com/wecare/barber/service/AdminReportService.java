package com.wecare.barber.service;

import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.BookingStatus;
import com.wecare.barber.domain.DepositStatus;
import com.wecare.barber.domain.Role;
import com.wecare.barber.dto.AdminReportDtos.*;
import com.wecare.barber.repo.AdminReportRepository;
import com.wecare.barber.repo.BarberContractRepository;
import com.wecare.barber.web.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Platform-wide numbers for the admin (never moderators): users, shops, bookings, deposits and contract income.
 * Date ranges are whole days in the market's time zone (app.region.time-zone), both ends included.
 */
@Service
@Transactional(readOnly = true)
public class AdminReportService {

    public static final int PAGE_SIZE = 50;
    /** "Expiring" means the contract ends within this many days. */
    public static final int EXPIRING_DAYS = 30;
    /** Default range when the admin doesn't pick one: the last 30 days, today included. */
    static final int DEFAULT_RANGE_DAYS = 30;
    /** Longest range a report may cover, so one request can't scan years of data by accident. */
    static final int MAX_RANGE_DAYS = 3 * 366;
    /** CSV export stops here; narrow the dates for more. */
    static final int CSV_MAX_ROWS = 20_000;

    /** Deposits that reached the payment provider: still held, returned, or kept. */
    static final List<DepositStatus> MONEY_MOVED = List.of(DepositStatus.PAID, DepositStatus.REFUNDED, DepositStatus.FORFEITED);

    private final AdminReportRepository reports;
    private final BarberContractRepository contracts;
    private final Clock clock;
    private final ZoneId zone;
    private final String currency;

    public AdminReportService(AdminReportRepository reports, BarberContractRepository contracts, Clock clock,
                              @Value("${app.region.time-zone}") String timeZone,
                              @Value("${app.region.currency}") String currency) {
        this.reports = reports;
        this.contracts = contracts;
        this.clock = clock;
        this.zone = ZoneId.of(timeZone);
        this.currency = currency;
    }

    /** Today in the market's time zone. */
    public LocalDate today() {
        return LocalDate.now(clock.withZone(zone));
    }

    /** Fills in the default range and checks the dates. */
    public DateRange range(LocalDate from, LocalDate to) {
        LocalDate end = to != null ? to : (from != null ? from.plusDays(DEFAULT_RANGE_DAYS - 1) : today());
        LocalDate start = from != null ? from : end.minusDays(DEFAULT_RANGE_DAYS - 1);
        if (end.isBefore(start)) throw ApiException.badRequest("'to' must be on or after 'from'");
        if (start.plusDays(MAX_RANGE_DAYS).isBefore(end)) {
            throw ApiException.badRequest("Pick a range of at most " + MAX_RANGE_DAYS + " days");
        }
        return new DateRange(start, end, zone);
    }

    public SummaryResponse summary(LocalDate from, LocalDate to) {
        DateRange r = range(from, to);

        Map<Role, Long> users = zeroes(Role.class);
        reports.countUsersByRole().forEach(row -> users.put((Role) row[0], ((Number) row[1]).longValue()));
        long totalUsers = users.values().stream().mapToLong(Long::longValue).sum();

        Map<BookingStatus, Long> bookings = zeroes(BookingStatus.class);
        reports.countBookingsByStatus(r.startLocal(), r.endLocalExclusive())
                .forEach(row -> bookings.put((BookingStatus) row[0], ((Number) row[1]).longValue()));
        long totalBookings = bookings.values().stream().mapToLong(Long::longValue).sum();

        Map<DepositStatus, Money> deposits = new EnumMap<>(DepositStatus.class);
        reports.sumDepositsByStatus(MONEY_MOVED, r.startInstant(), r.endInstantExclusive()).forEach(row ->
                deposits.put((DepositStatus) row[0], new Money(((Number) row[1]).longValue(), toMoney(row[2]))));
        Money paid = deposits.getOrDefault(DepositStatus.PAID, Money.ZERO);
        Money refunded = deposits.getOrDefault(DepositStatus.REFUNDED, Money.ZERO);
        Money forfeited = deposits.getOrDefault(DepositStatus.FORFEITED, Money.ZERO);
        Money collected = new Money(paid.count() + refunded.count() + forfeited.count(),
                paid.amount().add(refunded.amount()).add(forfeited.amount()));

        LocalDate today = today();
        Contracts c = new Contracts(
                contracts.countActiveOn(today),
                contracts.countActiveEndingBy(today, today.plusDays(EXPIRING_DAYS)),
                EXPIRING_DAYS,
                contracts.countPaidBetween(r.startInstant(), r.endInstantExclusive()),
                toMoney(contracts.sumPaidBetween(r.startInstant(), r.endInstantExclusive())));

        return new SummaryResponse(r.from(), r.to(), currency, users, totalUsers,
                reports.countShops(), reports.countListedShops(),
                bookings, totalBookings, bookings.get(BookingStatus.NO_SHOW),
                new Deposits(collected, paid, refunded, forfeited), c);
    }

    /** Every booking on the platform starting in the range, latest start first. */
    public PageResponse<AdminBookingRow> bookings(BookingStatus status, LocalDate from, LocalDate to, int page) {
        DateRange r = range(from, to);
        PageRequest p = PageRequest.of(checkPage(page), PAGE_SIZE,
                Sort.by(Sort.Order.desc("startTime"), Sort.Order.desc("id")));
        Page<Booking> result = status == null
                ? reports.findByStartTimeGreaterThanEqualAndStartTimeLessThan(r.startLocal(), r.endLocalExclusive(), p)
                : reports.findByStatusAndStartTimeGreaterThanEqualAndStartTimeLessThan(status, r.startLocal(), r.endLocalExclusive(), p);
        return toPage(result, AdminBookingRow::of);
    }

    /** Deposits paid in the range (still held, refunded or forfeited), latest payment first. */
    public PageResponse<PaymentRow> payments(LocalDate from, LocalDate to, int page) {
        return toPage(paymentsPage(range(from, to), PageRequest.of(checkPage(page), PAGE_SIZE, paymentSort())), PaymentRow::of);
    }

    /** The same list as {@link #payments} as a CSV file Excel opens directly (UTF-8 with BOM, so Arabic names show). */
    public byte[] paymentsCsv(LocalDate from, LocalDate to) {
        DateRange r = range(from, to);
        List<Booking> rows = paymentsPage(r, PageRequest.of(0, CSV_MAX_ROWS, paymentSort())).getContent();
        DateTimeFormatter local = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
        StringBuilder sb = new StringBuilder("﻿");
        line(sb, "Booking ID", "Paid at (" + zone.getId() + ")", "Payment reference", "Method", "Amount (" + currency + ")",
                "Deposit status", "Booking status", "Appointment", "Shop", "Customer", "Customer email");
        for (Booking b : rows) {
            line(sb,
                    String.valueOf(b.getId()),
                    b.getDepositPaidAt() == null ? "" : local.format(b.getDepositPaidAt().atZone(zone)),
                    b.getPaymentReference(),
                    b.getPaymentMethod() == null ? "" : b.getPaymentMethod().name(),
                    b.getDepositAmount() == null ? "" : b.getDepositAmount().toPlainString(),
                    b.getDepositStatus().name(),
                    b.getStatus().name(),
                    b.getStartTime() == null ? "" : local.format(b.getStartTime()),
                    b.getShop().getName(),
                    b.getCustomer().getFullName(),
                    b.getCustomer().getEmail());
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private Page<Booking> paymentsPage(DateRange r, PageRequest p) {
        return reports.findByDepositStatusInAndDepositPaidAtGreaterThanEqualAndDepositPaidAtLessThan(
                MONEY_MOVED, r.startInstant(), r.endInstantExclusive(), p);
    }

    private static Sort paymentSort() {
        return Sort.by(Sort.Order.desc("depositPaidAt"), Sort.Order.desc("id"));
    }

    private static int checkPage(int page) {
        if (page < 0) throw ApiException.badRequest("'page' must be 0 or more");
        return page;
    }

    private static <T> PageResponse<T> toPage(Page<Booking> page, Function<Booking, T> map) {
        return new PageResponse<>(page.getContent().stream().map(map).toList(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }

    private static <E extends Enum<E>> Map<E, Long> zeroes(Class<E> type) {
        Map<E, Long> m = new EnumMap<>(type);
        for (E e : type.getEnumConstants()) m.put(e, 0L);
        return m;
    }

    private static BigDecimal toMoney(Object v) {
        BigDecimal d = v instanceof BigDecimal b ? b : v == null ? BigDecimal.ZERO : new BigDecimal(v.toString());
        return d.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    /** One CSV line. Quotes every field, and defuses text Excel would run as a formula (=, +, -, @). */
    private static void line(StringBuilder sb, String... fields) {
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) sb.append(',');
            String f = fields[i] == null ? "" : fields[i];
            if (!f.isEmpty() && "=+-@\t\r".indexOf(f.charAt(0)) >= 0 && !f.matches("-?\\d+(\\.\\d+)?")) f = "'" + f;
            sb.append('"').append(f.replace("\"", "\"\"")).append('"');
        }
        sb.append("\r\n");
    }

    /** Whole days [from, to] in the market's time zone. */
    public record DateRange(LocalDate from, LocalDate to, ZoneId zone) {
        /** Booking start times are stored in the shop's local time (the market's zone). */
        LocalDateTime startLocal() { return from.atStartOfDay(); }
        LocalDateTime endLocalExclusive() { return to.plusDays(1).atStartOfDay(); }
        Instant startInstant() { return from.atStartOfDay(zone).toInstant(); }
        Instant endInstantExclusive() { return to.plusDays(1).atStartOfDay(zone).toInstant(); }
    }
}
