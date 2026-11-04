package com.wecare.barber.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * Where a barber / salon owner works, given at sign-up. City and address are required for shop owners;
 * area and the map point (from "use my location") are optional. The columns are nullable so existing rows
 * and customers, who have no location, still load.
 */
@Embeddable
public class OwnerLocation {

    @Column(name = "location_city", length = 80)
    private String city;

    @Column(name = "location_area", length = 80)
    private String area;

    @Column(name = "location_address", length = 300)
    private String address;

    @Column(name = "location_latitude")
    private Double latitude;

    @Column(name = "location_longitude")
    private Double longitude;

    protected OwnerLocation() {
    }

    public OwnerLocation(String city, String area, String address, Double latitude, Double longitude) {
        this.city = city;
        this.area = area;
        this.address = address;
        this.latitude = latitude;
        this.longitude = longitude;
    }

    public String getCity() { return city; }
    public String getArea() { return area; }
    public String getAddress() { return address; }
    public Double getLatitude() { return latitude; }
    public Double getLongitude() { return longitude; }
}
