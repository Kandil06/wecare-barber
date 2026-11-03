package com.wecare.barber.domain;

import jakarta.persistence.*;

import java.time.Instant;

/** A customer's rating of a completed booking. One review per booking. */
@Entity
@Table(name = "reviews", indexes = {
        @Index(columnList = "shop_id"),
        @Index(columnList = "customer_id")
})
public class Review {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private Shop shop;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private User customer;

    @OneToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(unique = true)
    private Booking booking;

    /** 1 to 5 stars. */
    @Column(nullable = false)
    private int rating;

    @Column(length = 2000)
    private String comment;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    /** Last time a user reported this review; cleared when the admin keeps it. */
    private Instant reportedAt;

    /** Set when the admin removes the review: it no longer shows or counts towards the shop's rating. */
    private Instant hiddenAt;

    protected Review() {
    }

    public Review(Booking booking, int rating, String comment) {
        this.booking = booking;
        this.shop = booking.getShop();
        this.customer = booking.getCustomer();
        this.rating = rating;
        this.comment = comment;
    }

    public Long getId() { return id; }
    public Shop getShop() { return shop; }
    public User getCustomer() { return customer; }
    public Booking getBooking() { return booking; }
    public int getRating() { return rating; }
    public String getComment() { return comment; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getReportedAt() { return reportedAt; }
    public void setReportedAt(Instant reportedAt) { this.reportedAt = reportedAt; }
    public Instant getHiddenAt() { return hiddenAt; }
    public void setHiddenAt(Instant hiddenAt) { this.hiddenAt = hiddenAt; }
}
