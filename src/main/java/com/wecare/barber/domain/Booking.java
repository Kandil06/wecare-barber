package com.wecare.barber.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "bookings", indexes = @Index(columnList = "shop_id,startTime"))
public class Booking {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private Shop shop;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private User customer;

    @ManyToMany
    @JoinTable(name = "booking_services")
    private List<ServiceOffering> services = new ArrayList<>();

    @Column(nullable = false)
    private LocalDateTime startTime;

    @Column(nullable = false)
    private LocalDateTime endTime;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal totalPrice;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BookingStatus status = BookingStatus.PENDING;

    private boolean atHome;
    private String homeAddress;
    private Double homeLatitude;
    private Double homeLongitude;

    @Column(length = 1000)
    private String notes;

    /** Part of the deposit the customer lost by cancelling late or not showing up. */
    @Column(precision = 10, scale = 2)
    private BigDecimal cancellationFee = BigDecimal.ZERO;

    @Column(precision = 10, scale = 2)
    private BigDecimal depositAmount = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private DepositStatus depositStatus = DepositStatus.NOT_DUE;

    @Enumerated(EnumType.STRING)
    private PaymentMethod paymentMethod;

    /** Payment provider's transaction id, needed for refunds. */
    private String paymentReference;

    private Instant depositPaidAt;

    /**
     * Unguessable reference of the customer's latest hosted checkout (Paymob special_reference). The return page
     * looks the booking up by it, so nobody can read another booking's payment status by trying ids.
     */
    @Column(length = 64, unique = true)
    private String paymentCheckoutRef;

    /** When the "appointment soon" reminder went out; null = not yet. Nullable so the live schema update works. */
    private Instant reminderSentAt;

    @OneToOne(mappedBy = "booking", fetch = FetchType.LAZY)
    private Review review;

    private Instant createdAt = Instant.now();

    /** How many times the customer moved this booking; null on rows created before the column existed. */
    private Integer rescheduleCount;

    protected Booking() {
    }

    public Booking(Shop shop, User customer) {
        this.shop = shop;
        this.customer = customer;
    }

    public Long getId() { return id; }
    public Shop getShop() { return shop; }
    public User getCustomer() { return customer; }
    public List<ServiceOffering> getServices() { return services; }
    public LocalDateTime getStartTime() { return startTime; }
    public void setStartTime(LocalDateTime startTime) { this.startTime = startTime; }
    public LocalDateTime getEndTime() { return endTime; }
    public void setEndTime(LocalDateTime endTime) { this.endTime = endTime; }
    public BigDecimal getTotalPrice() { return totalPrice; }
    public void setTotalPrice(BigDecimal totalPrice) { this.totalPrice = totalPrice; }
    public BookingStatus getStatus() { return status; }
    public void setStatus(BookingStatus status) { this.status = status; }
    public boolean isAtHome() { return atHome; }
    public void setAtHome(boolean atHome) { this.atHome = atHome; }
    public String getHomeAddress() { return homeAddress; }
    public void setHomeAddress(String homeAddress) { this.homeAddress = homeAddress; }
    public Double getHomeLatitude() { return homeLatitude; }
    public void setHomeLatitude(Double homeLatitude) { this.homeLatitude = homeLatitude; }
    public Double getHomeLongitude() { return homeLongitude; }
    public void setHomeLongitude(Double homeLongitude) { this.homeLongitude = homeLongitude; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public BigDecimal getCancellationFee() { return cancellationFee; }
    public void setCancellationFee(BigDecimal cancellationFee) { this.cancellationFee = cancellationFee; }
    public BigDecimal getDepositAmount() { return depositAmount; }
    public void setDepositAmount(BigDecimal depositAmount) { this.depositAmount = depositAmount; }
    public DepositStatus getDepositStatus() { return depositStatus; }
    public void setDepositStatus(DepositStatus depositStatus) { this.depositStatus = depositStatus; }
    public PaymentMethod getPaymentMethod() { return paymentMethod; }
    public void setPaymentMethod(PaymentMethod paymentMethod) { this.paymentMethod = paymentMethod; }
    public String getPaymentReference() { return paymentReference; }
    public void setPaymentReference(String paymentReference) { this.paymentReference = paymentReference; }
    public Instant getDepositPaidAt() { return depositPaidAt; }
    public void setDepositPaidAt(Instant depositPaidAt) { this.depositPaidAt = depositPaidAt; }
    public String getPaymentCheckoutRef() { return paymentCheckoutRef; }
    public void setPaymentCheckoutRef(String paymentCheckoutRef) { this.paymentCheckoutRef = paymentCheckoutRef; }
    public Instant getReminderSentAt() { return reminderSentAt; }
    public void setReminderSentAt(Instant reminderSentAt) { this.reminderSentAt = reminderSentAt; }
    public Review getReview() { return review; }
    public Instant getCreatedAt() { return createdAt; }
    public int getRescheduleCount() { return rescheduleCount == null ? 0 : rescheduleCount; }
    public void setRescheduleCount(int rescheduleCount) { this.rescheduleCount = rescheduleCount; }
}
