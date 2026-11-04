package com.wecare.barber.config;

import com.wecare.barber.domain.*;
import com.wecare.barber.repo.BookingRepository;
import com.wecare.barber.repo.ReviewRepository;
import com.wecare.barber.repo.ShopRepository;
import com.wecare.barber.repo.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.LocalTime;

/**
 * Dev-only sample data: an admin and a moderator (only when {@code app.seed-demo-admin} is on), a customer,
 * a barber shop with every barber service, and a women's salon.
 */
@Component
@ConditionalOnProperty(name = "app.seed-demo-data", havingValue = "true")
public class DemoDataSeeder implements CommandLineRunner {

    private final UserRepository users;
    private final ShopRepository shops;
    private final BookingRepository bookings;
    private final ReviewRepository reviews;
    private final PasswordEncoder encoder;
    private final boolean seedAdmin;
    private final String demoPassword;
    private final String timeZone;
    private final Clock clock;

    public DemoDataSeeder(UserRepository users, ShopRepository shops, BookingRepository bookings,
                          ReviewRepository reviews, PasswordEncoder encoder,
                          @Value("${app.seed-demo-admin:false}") boolean seedAdmin,
                          @Value("${app.demo-password:password123}") String demoPassword,
                          @Value("${app.region.time-zone}") String timeZone, Clock clock) {
        this.timeZone = timeZone;
        this.clock = clock;
        this.seedAdmin = seedAdmin;
        this.demoPassword = demoPassword;
        this.users = users;
        this.shops = shops;
        this.bookings = bookings;
        this.reviews = reviews;
        this.encoder = encoder;
    }

    @Override
    @Transactional
    public void run(String... args) {
        // The database now survives restarts, so each demo account is only created if it's missing.
        // Shops and sample reviews are created together with the accounts that own them.
        if (demoPassword == null || demoPassword.isBlank()) {
            throw new IllegalStateException("Set DEMO_PASSWORD to seed the demo accounts");
        }
        String pw = encoder.encode(demoPassword);
        // Never in production: a demo admin with a known password could read every owner's ID photos.
        // The real admin comes from ADMIN_EMAIL / ADMIN_PASSWORD (AdminAccountInitializer).
        if (seedAdmin && !users.existsByEmailIgnoreCase("admin@wecare.app")) {
            users.save(new User("admin@wecare.app", pw, "Platform Admin", null, Role.ADMIN));
        }
        // Same gate as the admin: a moderator can't change platform settings, but it can see owners' ID photos.
        if (seedAdmin && !users.existsByEmailIgnoreCase("moderator@wecare.app")) {
            users.save(new User("moderator@wecare.app", pw, "Demo Moderator", null, Role.MODERATOR));
        }
        if (!users.existsByEmailIgnoreCase("customer@wecare.app")) {
            users.save(new User("customer@wecare.app", pw, "Demo Customer", "+201000000003", Role.CUSTOMER));
        }
        if (users.existsByEmailIgnoreCase("barber@wecare.app") || users.existsByEmailIgnoreCase("salon@wecare.app")) {
            return; // shops already seeded on an earlier start
        }
        User customer = users.findByEmailIgnoreCase("customer@wecare.app").orElseThrow();
        User barber = users.save(new User("barber@wecare.app", pw, "Demo Barber", "+201000000001", Role.SHOP_OWNER));
        User salonOwner = users.save(new User("salon@wecare.app", pw, "Demo Salon Owner", "+201000000002", Role.SHOP_OWNER));
        // Demo shops are visible straight away; real owners wait for an admin to check their ID.
        barber.setVerificationStatus(VerificationStatus.APPROVED);
        salonOwner.setVerificationStatus(VerificationStatus.APPROVED);

        // Prices in EGP
        Shop weCare = shop(barber, "We Care - Barber Workshop", ShopType.MEN, "Cairo",
                "26 July St, Zamalek, Cairo", 30.0626, 31.2197, 3);
        weCare.setPhone("+201000000001");
        weCare.setHomeServiceAvailable(true);
        weCare.setHomeServiceFee(new BigDecimal("150"));
        weCare.setHomeServiceRadiusKm(15);
        weCare.setFeatured(true);
        add(weCare, ServiceCategory.MEN_PACKAGE, "Gentleman package (haircut, beard, facial)", "600", 90, false);
        add(weCare, ServiceCategory.MEN_PACKAGE, "Groom-ready package (cut, beard, facial, massage)", "1300", 150, false);
        add(weCare, ServiceCategory.HAIRCUT, "Classic haircut", "150", 30, true);
        add(weCare, ServiceCategory.HAIRCUT, "Skin fade", "200", 45, true);
        add(weCare, ServiceCategory.HAIR_SCALP_TREATMENT, "Scalp detox treatment", "400", 40, false);
        add(weCare, ServiceCategory.BEARD_STYLING, "Beard trim and line-up", "100", 20, true);
        add(weCare, ServiceCategory.FACIAL_SKIN_CARE, "Deep cleansing facial", "450", 45, false);
        add(weCare, ServiceCategory.VIP_TREATMENT, "VIP package (cut, beard, facial, massage)", "1500", 120, false);
        add(weCare, ServiceCategory.HAND_FOOT_CARE, "Manicure and pedicure", "400", 60, false);
        add(weCare, ServiceCategory.ADVANCED_SKIN_CARE, "Hydrafacial", "1200", 60, false);
        add(weCare, ServiceCategory.MASSAGE, "Head and shoulder massage", "350", 30, true);
        add(weCare, ServiceCategory.HAIR_BEARD_COLOURING, "Hair and beard colouring", "600", 60, false);
        add(weCare, ServiceCategory.TONER_COLOUR_CORRECTION, "Toner / colour correction", "800", 75, false);
        add(weCare, ServiceCategory.HENNA, "Henna for hair or beard", "250", 45, true);
        add(weCare, ServiceCategory.BEARD_STRAIGHTENING, "Beard straightening", "300", 30, false);
        add(weCare, ServiceCategory.PROTEIN_KERATIN, "Protein / keratin treatment", "1500", 120, false);
        add(weCare, ServiceCategory.GROOM_SERVICES, "Groom package (wedding day)", "3000", 180, true);
        add(weCare, ServiceCategory.HOME_BARBERING, "Home haircut and beard", "600", 60, true);
        weCare = shops.save(weCare);

        Shop salon = shop(salonOwner, "Rose Beauty Salon", ShopType.WOMEN, "Giza",
                "Mossadak St, Dokki, Giza", 30.0383, 31.2105, 4);
        salon.setPhone("+201000000002");
        add(salon, ServiceCategory.WOMEN_PACKAGE, "Glow package (blow-dry, facial, gel nails)", "900", 120, false);
        add(salon, ServiceCategory.WOMEN_PACKAGE, "Bride-to-be package (hair, makeup, nails)", "6000", 240, false);
        add(salon, ServiceCategory.WOMEN_HAIR, "Blow-dry and styling", "300", 45, false);
        add(salon, ServiceCategory.WOMEN_HAIR, "Balayage", "3500", 180, false);
        add(salon, ServiceCategory.FACIAL_EYEBROW, "Eyebrow threading", "80", 15, false);
        add(salon, ServiceCategory.NAILS, "Gel polish", "350", 45, false);
        add(salon, ServiceCategory.HAIR_REMOVAL, "Full-body waxing", "1200", 90, false);
        add(salon, ServiceCategory.MAKEUP, "Evening and party makeup", "1500", 60, false);
        add(salon, ServiceCategory.BRIDAL_OCCASION, "Bridal hair and makeup package", "12000", 240, false);
        add(salon, ServiceCategory.HIJAB_STYLING, "Hijab styling for occasions", "400", 30, false);
        salon = shops.save(salon);

        pastVisit(customer, weCare, 5, "Best fade in Zamalek, very clean shop.");
        pastVisit(customer, salon, 4, "Lovely staff, the blow-dry lasted all week.");
    }

    /** A completed booking from last week with its review, so ratings show up in the demo. */
    private void pastVisit(User customer, Shop shop, int stars, String comment) {
        ServiceOffering service = shop.getServices().get(2);
        LocalDateTime start = LocalDate.now(clock.withZone(ZoneId.of(timeZone))).minusDays(7).atTime(15, 0);
        Booking b = new Booking(shop, customer);
        b.getServices().add(service);
        b.setStartTime(start);
        b.setEndTime(start.plusMinutes(service.getDurationMinutes()));
        b.setTotalPrice(service.getPrice());
        b.setStatus(BookingStatus.COMPLETED);
        reviews.save(new Review(bookings.save(b), stars, comment));
    }

    private Shop shop(User owner, String name, ShopType type, String city, String address,
                             double lat, double lng, int chairs) {
        Shop s = new Shop(owner, name);
        s.setShopType(type);
        s.setCity(city);
        s.setAddress(address);
        s.setTimeZone(timeZone);
        s.setLatitude(lat);
        s.setLongitude(lng);
        s.setChairs(chairs);
        for (DayOfWeek d : DayOfWeek.values()) {
            // Egyptian barbers work late; Friday opens after prayers
            boolean friday = d == DayOfWeek.FRIDAY;
            s.getWorkingHours().add(new WorkingHours(s, d, friday ? LocalTime.of(14, 0) : LocalTime.of(11, 0),
                    LocalTime.of(23, 59), false));
        }
        return s;
    }

    private static void add(Shop shop, ServiceCategory cat, String name, String price, int minutes, boolean atHome) {
        ServiceOffering o = new ServiceOffering(shop);
        o.setCategory(cat);
        o.setName(name);
        o.setPrice(new BigDecimal(price));
        o.setDurationMinutes(minutes);
        o.setAvailableAtHome(atHome);
        shop.getServices().add(o);
    }
}
