package com.wecare.barber.web;

import com.wecare.barber.domain.BookingStatus;
import com.wecare.barber.dto.AdminReportDtos.*;
import com.wecare.barber.service.AdminReportService;
import com.wecare.barber.service.BarberContractService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/**
 * Admin-only (never moderators, see SecurityConfig): platform reports, the deposit reconciliation list and
 * barbers' yearly contracts. Dates are yyyy-MM-dd in the market's time zone; the default range is the last 30 days.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminReportController {

    private final AdminReportService reports;
    private final BarberContractService contracts;
    private final com.wecare.barber.service.BookingService bookingService;

    public AdminReportController(AdminReportService reports, BarberContractService contracts,
                                 com.wecare.barber.service.BookingService bookingService) {
        this.reports = reports;
        this.contracts = contracts;
        this.bookingService = bookingService;
    }

    @GetMapping("/reports/summary")
    public SummaryResponse summary(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return reports.summary(from, to);
    }

    /** Every booking on the platform, 50 per page, latest appointment first. */
    @GetMapping("/bookings")
    public PageResponse<AdminBookingRow> bookings(@RequestParam(required = false) BookingStatus status,
                                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                  @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                  @RequestParam(defaultValue = "0") int page) {
        return reports.bookings(status, from, to, page);
    }

    /** Deposits paid in the range (held, refunded or forfeited) with their Paymob reference. ?format=csv for Excel. */
    @GetMapping("/payments")
    public ResponseEntity<?> payments(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(required = false) String format) {
        if (format != null && format.equalsIgnoreCase("csv")) return paymentsCsv(from, to);
        if (format != null && !format.isBlank() && !format.equalsIgnoreCase("json")) {
            throw ApiException.badRequest("format must be json or csv");
        }
        return ResponseEntity.ok(reports.payments(from, to, page));
    }

    @GetMapping("/payments.csv")
    public ResponseEntity<byte[]> paymentsCsv(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        AdminReportService.DateRange r = reports.range(from, to);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("wecare-payments-" + r.from() + "-to-" + r.to() + ".csv").build().toString())
                .cacheControl(CacheControl.noStore()) // customer names and emails
                .body(reports.paymentsCsv(r.from(), r.to()));
    }

    /**
     * Payment-link mode: the admin found the customer's payment in the provider's dashboard and marks the booking
     * fee paid. Body (optional): {"reference": "provider transaction id"}.
     */
    @PostMapping("/bookings/{id}/deposit-paid")
    public com.wecare.barber.dto.Dtos.BookingResponse markDepositPaid(
            @PathVariable Long id, @RequestBody(required = false) java.util.Map<String, String> body) {
        String ref = body == null ? null : body.get("reference");
        if (ref != null && ref.length() > 200) throw ApiException.badRequest("reference is too long");
        return bookingService.markDepositPaidByAdmin(id, ref);
    }

    // ---------- Contracts ----------

    /** ?status=active|expiring|expired|unpaid; soonest end date first. */
    @GetMapping("/contracts")
    public List<ContractResponse> contracts(@RequestParam(required = false) String status) {
        return contracts.list(status);
    }

    /** Shop owners and their shops, to fill the contract form. */
    @GetMapping("/contracts/owners")
    public List<ContractOwnerOption> contractOwners() {
        return contracts.owners();
    }

    @PostMapping("/contracts")
    @ResponseStatus(HttpStatus.CREATED)
    public ContractResponse createContract(@Valid @RequestBody ContractRequest req) {
        return contracts.create(req);
    }

    @PutMapping("/contracts/{id}")
    public ContractResponse updateContract(@PathVariable Long id, @Valid @RequestBody ContractRequest req) {
        return contracts.update(id, req);
    }

    @PostMapping("/contracts/{id}/paid")
    public ContractResponse markPaid(@PathVariable Long id, @Valid @RequestBody(required = false) MarkPaidRequest req) {
        return contracts.markPaid(id, req);
    }
}
