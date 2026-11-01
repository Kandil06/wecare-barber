package com.wecare.barber.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;

/** A service a shop sells, with its own price and expected duration set by the shop. */
@Entity
@Table(name = "service_offerings")
public class ServiceOffering {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private Shop shop;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ServiceCategory category;

    @Column(nullable = false)
    private String name;

    @Column(length = 1000)
    private String description;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    /** Expected duration in minutes, chosen by the shop. Drives slot availability. */
    @Column(nullable = false)
    private int durationMinutes;

    /** Can this service be done at the customer's home (if the shop offers home service)? */
    private boolean availableAtHome;

    private boolean active = true;

    protected ServiceOffering() {
    }

    public ServiceOffering(Shop shop) {
        this.shop = shop;
    }

    public Long getId() { return id; }
    public Shop getShop() { return shop; }
    public ServiceCategory getCategory() { return category; }
    public void setCategory(ServiceCategory category) { this.category = category; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal price) { this.price = price; }
    public int getDurationMinutes() { return durationMinutes; }
    public void setDurationMinutes(int durationMinutes) { this.durationMinutes = durationMinutes; }
    public boolean isAvailableAtHome() { return availableAtHome; }
    public void setAvailableAtHome(boolean availableAtHome) { this.availableAtHome = availableAtHome; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
