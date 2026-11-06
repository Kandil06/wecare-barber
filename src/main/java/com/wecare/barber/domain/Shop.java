package com.wecare.barber.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** A barber workshop or salon, registered by a SHOP_OWNER under their own name / brand. */
@Entity
@Table(name = "shops", indexes = @Index(columnList = "latitude,longitude"))
public class Shop {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    private User owner;

    /** Shop name or brand, e.g. "We Care - Barber Workshop". */
    @Column(nullable = false)
    private String name;

    @Column(length = 2000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ShopType shopType = ShopType.MEN;

    private String phone;
    private String logoUrl;

    // Location
    private String address;
    private String city;
    /** IANA zone, e.g. "Africa/Cairo". Opening hours and bookings are in this local time. */
    @Column(nullable = false)
    private String timeZone; // set from app.region.time-zone when the shop is created
    @Column(nullable = false)
    private double latitude;
    @Column(nullable = false)
    private double longitude;

    /** How many customers can be served at the same time (chairs / staff). */
    private int chairs = 1;

    /** Granularity of bookable start times, in minutes. */
    private int slotIntervalMinutes = 15;

    // Home service (barber / stylist visits the customer)
    private boolean homeServiceAvailable;
    private BigDecimal homeServiceFee = BigDecimal.ZERO;
    private double homeServiceRadiusKm = 10;

    /** Paid promotion: shown first in search results and in the "featured" ad slot. */
    private boolean featured;

    private boolean active = true;

    /** Set when an admin or moderator hides the shop from customers (separate from the owner's own on/off switch). */
    private java.time.Instant hiddenAt;
    @Column(length = 500)
    private String hiddenReason;

    @OneToMany(mappedBy = "shop", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("dayOfWeek")
    private List<WorkingHours> workingHours = new ArrayList<>();

    @OneToMany(mappedBy = "shop", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ServiceOffering> services = new ArrayList<>();

    protected Shop() {
    }

    public Shop(User owner, String name) {
        this.owner = owner;
        this.name = name;
    }

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public ShopType getShopType() { return shopType; }
    public void setShopType(ShopType shopType) { this.shopType = shopType; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getLogoUrl() { return logoUrl; }
    public void setLogoUrl(String logoUrl) { this.logoUrl = logoUrl; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getTimeZone() { return timeZone; }
    public void setTimeZone(String timeZone) { this.timeZone = timeZone; }
    public double getLatitude() { return latitude; }
    public void setLatitude(double latitude) { this.latitude = latitude; }
    public double getLongitude() { return longitude; }
    public void setLongitude(double longitude) { this.longitude = longitude; }
    public int getChairs() { return chairs; }
    public void setChairs(int chairs) { this.chairs = chairs; }
    public int getSlotIntervalMinutes() { return slotIntervalMinutes; }
    public void setSlotIntervalMinutes(int slotIntervalMinutes) { this.slotIntervalMinutes = slotIntervalMinutes; }
    public boolean isHomeServiceAvailable() { return homeServiceAvailable; }
    public void setHomeServiceAvailable(boolean homeServiceAvailable) { this.homeServiceAvailable = homeServiceAvailable; }
    public BigDecimal getHomeServiceFee() { return homeServiceFee; }
    public void setHomeServiceFee(BigDecimal homeServiceFee) { this.homeServiceFee = homeServiceFee; }
    public double getHomeServiceRadiusKm() { return homeServiceRadiusKm; }
    public void setHomeServiceRadiusKm(double homeServiceRadiusKm) { this.homeServiceRadiusKm = homeServiceRadiusKm; }
    public boolean isFeatured() { return featured; }
    public void setFeatured(boolean featured) { this.featured = featured; }
    public boolean isActive() { return active; }

    /** Visible and bookable by customers: switched on by the owner, the owner's ID is approved, and the owner isn't banned. */
    public boolean isListed() {
        return active && hiddenAt == null && owner.getVerificationStatus() == VerificationStatus.APPROVED && !owner.isBanned();
    }
    public java.time.Instant getHiddenAt() { return hiddenAt; }
    public void setHiddenAt(java.time.Instant hiddenAt) { this.hiddenAt = hiddenAt; }
    public String getHiddenReason() { return hiddenReason; }
    public void setHiddenReason(String hiddenReason) { this.hiddenReason = hiddenReason; }
    public void setActive(boolean active) { this.active = active; }
    public List<WorkingHours> getWorkingHours() { return workingHours; }
    public List<ServiceOffering> getServices() { return services; }
}
