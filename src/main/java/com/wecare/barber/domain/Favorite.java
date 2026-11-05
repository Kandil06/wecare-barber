package com.wecare.barber.domain;

import jakarta.persistence.*;

import java.time.Instant;

/** A shop the user saved with the heart button. One row per user and shop. */
@Entity
@Table(name = "favorites",
        uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "shop_id"}),
        indexes = @Index(columnList = "shop_id"))
public class Favorite {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "shop_id")
    private Shop shop;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    protected Favorite() {
    }

    public Favorite(User user, Shop shop) {
        this.user = user;
        this.shop = shop;
    }

    public Long getId() { return id; }
    public User getUser() { return user; }
    public Shop getShop() { return shop; }
    public Instant getCreatedAt() { return createdAt; }
}
