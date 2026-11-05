package com.wecare.barber.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/**
 * A barber's / salon's yearly contract with We Care. This is the platform's only income (no booking commission).
 * The admin records it, and marks it paid when the money arrives.
 */
@Entity
@Table(name = "barber_contracts", indexes = @Index(columnList = "endDate"))
public class BarberContract {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** A SHOP_OWNER account. */
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private User owner;

    /** Optional: the shop the contract covers, when the owner has several. */
    @ManyToOne(fetch = FetchType.LAZY)
    private Shop shop;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal feeEgp;

    @Column(nullable = false)
    private LocalDate startDate;

    @Column(nullable = false)
    private LocalDate endDate;

    /** When the fee was received; null while unpaid. */
    private Instant paidAt;

    /** How it was paid, e.g. "Bank transfer 12/11" or "Cash, receipt 041". */
    @Column(length = 500)
    private String paymentNote;

    @Column(length = 2000)
    private String notes;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    protected BarberContract() {
    }

    public BarberContract(User owner) {
        this.owner = owner;
    }

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public void setOwner(User owner) { this.owner = owner; }
    public Shop getShop() { return shop; }
    public void setShop(Shop shop) { this.shop = shop; }
    public BigDecimal getFeeEgp() { return feeEgp; }
    public void setFeeEgp(BigDecimal feeEgp) { this.feeEgp = feeEgp; }
    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
    public Instant getPaidAt() { return paidAt; }
    public void setPaidAt(Instant paidAt) { this.paidAt = paidAt; }
    public String getPaymentNote() { return paymentNote; }
    public void setPaymentNote(String paymentNote) { this.paymentNote = paymentNote; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public Instant getCreatedAt() { return createdAt; }
}
