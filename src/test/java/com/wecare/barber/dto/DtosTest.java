package com.wecare.barber.dto;

import com.wecare.barber.domain.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DtosTest {

    @Test
    void userResponseOfMapsEntityFields() {
        User user = new User("ada@example.com", "hashed-password", "Ada Smith", "+12345", Role.ADMIN);

        Dtos.UserResponse response = Dtos.UserResponse.of(user);

        assertThat(response.id()).isNull();
        assertThat(response.email()).isEqualTo("ada@example.com");
        assertThat(response.fullName()).isEqualTo("Ada Smith");
        assertThat(response.phone()).isEqualTo("+12345");
        assertThat(response.role()).isEqualTo(Role.ADMIN);
    }

    @Test
    void serviceResponseOfUsesDisplayNameAndFlags() {
        ServiceOffering service = new ServiceOffering(new Shop(new User("owner@example.com", "hash", "Owner", null, Role.SHOP_OWNER), "Shop One"));
        service.setCategory(ServiceCategory.HAIRCUT);
        service.setName("Classic Cut");
        service.setDescription("Precision haircut");
        service.setPrice(new BigDecimal("42.50"));
        service.setDurationMinutes(45);
        service.setAvailableAtHome(true);
        service.setActive(true);

        Dtos.ServiceResponse response = Dtos.ServiceResponse.of(service);

        assertThat(response.category()).isEqualTo(ServiceCategory.HAIRCUT);
        assertThat(response.categoryName()).isEqualTo("Haircuts");
        assertThat(response.name()).isEqualTo("Classic Cut");
        assertThat(response.description()).isEqualTo("Precision haircut");
        assertThat(response.price()).isEqualByComparingTo("42.50");
        assertThat(response.durationMinutes()).isEqualTo(45);
        assertThat(response.availableAtHome()).isTrue();
        assertThat(response.active()).isTrue();
    }

    @Test
    void shopResponseOfMapsHoursAndFiltersInactiveServices() {
        User owner = new User("owner@example.com", "hash", "Owner", null, Role.SHOP_OWNER);
        Shop shop = new Shop(owner, "Trend Cuts");
        shop.setDescription("Men's grooming");
        shop.setShopType(ShopType.MEN);
        shop.setPhone("01000000000");
        shop.setLogoUrl("https://example.com/logo.png");
        shop.setAddress("Cairo");
        shop.setCity("Cairo");
        shop.setTimeZone("Africa/Cairo");
        shop.setLatitude(30.0444);
        shop.setLongitude(31.2357);
        shop.setChairs(2);
        shop.setSlotIntervalMinutes(15);
        shop.setHomeServiceAvailable(true);
        shop.setHomeServiceFee(new BigDecimal("20.00"));
        shop.setHomeServiceRadiusKm(12.5);
        shop.setFeatured(true);
        shop.setActive(true);

        WorkingHours hours = new WorkingHours(shop, DayOfWeek.MONDAY, LocalTime.of(10, 0), LocalTime.of(18, 0), false);
        shop.getWorkingHours().add(hours);

        ServiceOffering activeService = new ServiceOffering(shop);
        activeService.setCategory(ServiceCategory.HAIRCUT);
        activeService.setName("Classic Cut");
        activeService.setPrice(new BigDecimal("80.00"));
        activeService.setDurationMinutes(30);
        activeService.setAvailableAtHome(true);
        activeService.setActive(true);

        ServiceOffering inactiveService = new ServiceOffering(shop);
        inactiveService.setCategory(ServiceCategory.BEARD_STYLING);
        inactiveService.setName("Beard Trim");
        inactiveService.setPrice(new BigDecimal("45.00"));
        inactiveService.setDurationMinutes(20);
        inactiveService.setAvailableAtHome(false);
        inactiveService.setActive(false);

        shop.getServices().addAll(List.of(activeService, inactiveService));

        Dtos.ShopResponse response = Dtos.ShopResponse.of(shop, false);

        assertThat(response.name()).isEqualTo("Trend Cuts");
        assertThat(response.timeZone()).isEqualTo("Africa/Cairo");
        assertThat(response.workingHours()).hasSize(1);
        assertThat(response.workingHours().get(0).dayOfWeek()).isEqualTo(DayOfWeek.MONDAY);
        assertThat(response.workingHours().get(0).openTime()).isEqualTo(LocalTime.of(10, 0));
        assertThat(response.workingHours().get(0).closeTime()).isEqualTo(LocalTime.of(18, 0));
        assertThat(response.services()).hasSize(1);
        assertThat(response.services().get(0).name()).isEqualTo("Classic Cut");
        assertThat(response.services().get(0).active()).isTrue();
    }

    @Test
    void bookingResponseOfMapsBookingFields() {
        User owner = new User("owner@example.com", "hash", "Owner", null, Role.SHOP_OWNER);
        Shop shop = new Shop(owner, "Trend Cuts");
        shop.setName("Trend Cuts");

        User customer = new User("customer@example.com", "hash", "Customer", "+966500000000", Role.CUSTOMER);

        ServiceOffering service = new ServiceOffering(shop);
        service.setCategory(ServiceCategory.HAIRCUT);
        service.setName("Classic Cut");
        service.setPrice(new BigDecimal("90.00"));
        service.setDurationMinutes(30);
        service.setAvailableAtHome(false);
        service.setActive(true);

        Booking booking = new Booking(shop, customer);
        booking.setStartTime(LocalDateTime.of(2026, 11, 1, 10, 0));
        booking.setEndTime(LocalDateTime.of(2026, 11, 1, 10, 45));
        booking.setTotalPrice(new BigDecimal("90.00"));
        booking.setStatus(BookingStatus.CONFIRMED);
        booking.setAtHome(false);
        booking.setHomeAddress(null);
        booking.setNotes("Quick trim");
        booking.getServices().add(service);

        Dtos.BookingResponse response = Dtos.BookingResponse.of(booking, 3);

        assertThat(response.shopId()).isNull();
        assertThat(response.shopName()).isEqualTo("Trend Cuts");
        assertThat(response.customerId()).isNull();
        assertThat(response.customerName()).isEqualTo("Customer");
        assertThat(response.customerPhone()).isEqualTo("+966500000000");
        assertThat(response.services()).hasSize(1);
        assertThat(response.startTime()).isEqualTo(LocalDateTime.of(2026, 11, 1, 10, 0));
        assertThat(response.endTime()).isEqualTo(LocalDateTime.of(2026, 11, 1, 10, 45));
        assertThat(response.totalPrice()).isEqualByComparingTo("90.00");
        assertThat(response.status()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(response.notes()).isEqualTo("Quick trim");
        assertThat(response.depositStatus()).isEqualTo(DepositStatus.NOT_DUE);
        assertThat(response.freeCancellationUntil()).isEqualTo(LocalDateTime.of(2026, 11, 1, 7, 0));
        assertThat(response.reviewRating()).isNull();
    }
}
