package com.wecare.barber.service;

import com.wecare.barber.domain.BarberContract;
import com.wecare.barber.domain.Role;
import com.wecare.barber.domain.Shop;
import com.wecare.barber.domain.User;
import com.wecare.barber.dto.AdminReportDtos.*;
import com.wecare.barber.repo.BarberContractRepository;
import com.wecare.barber.repo.ShopRepository;
import com.wecare.barber.repo.UserRepository;
import com.wecare.barber.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** Yearly contracts with barbers and salons: the platform's income. Admin only. */
@Service
public class BarberContractService {

    private final BarberContractRepository contracts;
    private final UserRepository users;
    private final ShopRepository shops;
    private final AdminReportService reports;
    private final Clock clock;

    public BarberContractService(BarberContractRepository contracts, UserRepository users, ShopRepository shops,
                                 AdminReportService reports, Clock clock) {
        this.contracts = contracts;
        this.users = users;
        this.shops = shops;
        this.reports = reports;
        this.clock = clock;
    }

    /** status: active, expiring (active and ends within 30 days), expired, unpaid; empty for all. */
    @Transactional(readOnly = true)
    public List<ContractResponse> list(String status) {
        LocalDate today = reports.today();
        Predicate<ContractResponse> filter = switch (status == null ? "" : status.trim().toLowerCase(Locale.ROOT)) {
            case "" -> c -> true;
            case "active" -> c -> c.state() == ContractState.ACTIVE || c.state() == ContractState.EXPIRING;
            case "expiring" -> c -> c.state() == ContractState.EXPIRING;
            case "expired" -> c -> c.state() == ContractState.EXPIRED;
            case "unpaid" -> c -> !c.paid();
            default -> throw ApiException.badRequest("status must be active, expiring, expired or unpaid");
        };
        return contracts.findAllWithOwner().stream().map(c -> toResponse(c, today)).filter(filter).toList();
    }

    @Transactional
    public ContractResponse create(ContractRequest req) {
        BarberContract c = new BarberContract(owner(req.ownerId()));
        apply(c, req);
        return toResponse(contracts.save(c), reports.today());
    }

    @Transactional
    public ContractResponse update(Long id, ContractRequest req) {
        BarberContract c = find(id);
        c.setOwner(owner(req.ownerId()));
        apply(c, req);
        return toResponse(c, reports.today());
    }

    @Transactional
    public ContractResponse markPaid(Long id, MarkPaidRequest req) {
        BarberContract c = find(id);
        if (c.getPaidAt() != null) throw ApiException.conflict("This contract is already marked paid");
        c.setPaidAt(Instant.now(clock));
        if (req != null && req.paymentNote() != null && !req.paymentNote().isBlank()) c.setPaymentNote(req.paymentNote().trim());
        return toResponse(c, reports.today());
    }

    /** Shop owners (not deleted) and their shops, for the contract form. */
    @Transactional(readOnly = true)
    public List<ContractOwnerOption> owners() {
        Map<Long, List<ShopOption>> shopsByOwner = shops.findAll().stream()
                .sorted(Comparator.comparing(Shop::getName, String.CASE_INSENSITIVE_ORDER))
                .collect(Collectors.groupingBy(s -> s.getOwner().getId(),
                        Collectors.mapping(s -> new ShopOption(s.getId(), s.getName()), Collectors.toList())));
        return users.findByRole(Role.SHOP_OWNER).stream()
                .filter(u -> !u.isDeleted())
                .sorted(Comparator.comparing(User::getFullName, String.CASE_INSENSITIVE_ORDER))
                .map(u -> new ContractOwnerOption(u.getId(), u.getFullName(), u.getEmail(),
                        shopsByOwner.getOrDefault(u.getId(), List.of())))
                .toList();
    }

    private void apply(BarberContract c, ContractRequest req) {
        if (!req.endDate().isAfter(req.startDate())) throw ApiException.badRequest("End date must be after the start date");
        if (req.feeEgp().signum() < 0) throw ApiException.badRequest("Fee must be 0 or more");
        Shop shop = null;
        if (req.shopId() != null) {
            shop = shops.findById(req.shopId()).orElseThrow(() -> ApiException.notFound("Shop"));
            if (!shop.getOwner().getId().equals(c.getOwner().getId())) {
                throw ApiException.badRequest("That shop belongs to a different owner");
            }
        }
        c.setShop(shop);
        c.setFeeEgp(req.feeEgp().setScale(2, java.math.RoundingMode.HALF_UP));
        c.setStartDate(req.startDate());
        c.setEndDate(req.endDate());
        c.setPaymentNote(blankToNull(req.paymentNote()));
        c.setNotes(blankToNull(req.notes()));
    }

    private User owner(Long id) {
        User u = users.findById(id).orElseThrow(() -> ApiException.notFound("Owner"));
        if (u.getRole() != Role.SHOP_OWNER || u.isDeleted()) {
            throw ApiException.badRequest("The contract owner must be a shop owner account");
        }
        return u;
    }

    private BarberContract find(Long id) {
        return contracts.findById(id).orElseThrow(() -> ApiException.notFound("Contract"));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    static ContractResponse toResponse(BarberContract c, LocalDate today) {
        long daysLeft = ChronoUnit.DAYS.between(today, c.getEndDate());
        ContractState state = c.getEndDate().isBefore(today) ? ContractState.EXPIRED
                : c.getStartDate().isAfter(today) ? ContractState.UPCOMING
                : daysLeft <= AdminReportService.EXPIRING_DAYS ? ContractState.EXPIRING
                : ContractState.ACTIVE;
        User o = c.getOwner();
        Shop s = c.getShop();
        BigDecimal fee = c.getFeeEgp();
        return new ContractResponse(c.getId(), o.getId(), o.getFullName(), o.getEmail(),
                s == null ? null : s.getId(), s == null ? null : s.getName(),
                fee, c.getStartDate(), c.getEndDate(), c.getPaidAt() != null, c.getPaidAt(),
                c.getPaymentNote(), c.getNotes(), daysLeft, state, c.getCreatedAt());
    }
}
