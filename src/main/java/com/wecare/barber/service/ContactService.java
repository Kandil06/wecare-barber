package com.wecare.barber.service;

import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.BookingStatus;
import com.wecare.barber.domain.ServiceOffering;
import com.wecare.barber.domain.Shop;
import com.wecare.barber.dto.Dtos.ContactResponse;
import com.wecare.barber.repo.BookingRepository;
import com.wecare.barber.repo.ServiceOfferingRepository;
import com.wecare.barber.repo.ShopRepository;
import com.wecare.barber.security.AuthUser;
import com.wecare.barber.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** WhatsApp and call links for a shop, with a ready-made booking message in Arabic or English. */
@Service
@Transactional(readOnly = true)
public class ContactService {

    private static final Locale ARABIC = Locale.forLanguageTag("ar-EG");

    private final ShopRepository shops;
    private final ServiceOfferingRepository offerings;
    private final BookingRepository bookings;
    private final PhoneNumbers phones;

    public ContactService(ShopRepository shops, ServiceOfferingRepository offerings, BookingRepository bookings,
                          PhoneNumbers phones) {
        this.shops = shops;
        this.offerings = offerings;
        this.bookings = bookings;
        this.phones = phones;
    }

    /** Public, like the shop page. The services and time are optional: what the customer has picked so far. */
    public ContactResponse forShop(Long shopId, List<Long> serviceIds, LocalDateTime start, String lang) {
        Shop shop = shops.findById(shopId).filter(Shop::isListed).orElseThrow(() -> ApiException.notFound("Shop"));
        List<ServiceOffering> chosen = serviceIds == null || serviceIds.isEmpty() ? List.of()
                : offerings.findByShopIdAndIdIn(shopId, new LinkedHashSet<>(serviceIds)).stream()
                        .filter(ServiceOffering::isActive).toList();
        return contact(shop, null, false, chosen, start, lang);
    }

    /** Only for the customer who made the booking. */
    public ContactResponse forBooking(AuthUser caller, Long bookingId, String lang) {
        Booking b = bookings.findById(bookingId)
                .filter(x -> x.getCustomer().getId().equals(caller.id()))
                .orElseThrow(() -> ApiException.notFound("Booking"));
        return contact(b.getShop(), b.getId(), b.getStatus() == BookingStatus.CONFIRMED, b.getServices(),
                b.getStartTime(), lang);
    }

    private ContactResponse contact(Shop shop, Long bookingId, boolean accepted, Collection<ServiceOffering> services,
                                    LocalDateTime start, String lang) {
        boolean ar = lang != null && lang.toLowerCase(Locale.ROOT).startsWith("ar");
        String message = message(shop.getName(), bookingId, accepted, services, start, ar);
        // Shops saved before the number was checked may have none, or an invalid one: then there are no links.
        return phones.mobile(shop.getPhone())
                .map(p -> new ContactResponse(p, "tel:" + p, "https://wa.me/" + p.substring(1) + "?text="
                        + URLEncoder.encode(message, StandardCharsets.UTF_8).replace("+", "%20"), message))
                .orElseGet(() -> new ContactResponse(null, null, null, message));
    }

    private static String message(String shop, Long bookingId, boolean accepted, Collection<ServiceOffering> services,
                                  LocalDateTime start, boolean ar) {
        StringBuilder m = new StringBuilder();
        if (bookingId != null) {
            m.append(ar ? "مرحبًا " + shop + "، بخصوص حجزي رقم " + bookingId + " على وي كير:"
                    : "Hello " + shop + ", this is about my We Care booking #" + bookingId + ":");
        } else {
            m.append(ar ? "مرحبًا " + shop + "، أريد حجز موعد عن طريق وي كير."
                    : "Hello " + shop + ", I'd like to book an appointment through We Care.");
        }
        if (!services.isEmpty()) {
            m.append(ar ? "\nالخدمة: " : "\nService: ").append(services.stream().map(ServiceOffering::getName)
                    .collect(Collectors.joining(ar ? "، " : ", ")));
        }
        if (start != null) {
            Locale locale = ar ? ARABIC : Locale.ENGLISH;
            m.append(ar ? "\nالتاريخ: " : "\nDate: ")
                    .append(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", locale).format(start))
                    .append(ar ? "\nالوقت: " : "\nTime: ")
                    .append(DateTimeFormatter.ofPattern("h:mm a", locale).format(start));
        }
        // The deposit is sent only after the barber accepts, so it isn't mentioned before that.
        if (accepted) {
            m.append(ar ? "\nشكرًا لقبول الحجز. هل يوجد عربون؟ وكيف أرسله؟"
                    : "\nThanks for accepting my booking. Is there a deposit, and how do I send it?");
        }
        return m.toString();
    }
}
