package com.wecare.barber.web;

import com.wecare.barber.domain.PaymentMethod;
import com.wecare.barber.domain.ServiceCategory;
import com.wecare.barber.domain.ShopType;
import com.wecare.barber.dto.Dtos.AdConfigResponse;
import com.wecare.barber.dto.Dtos.CategoryResponse;
import com.wecare.barber.service.BookingPolicy;
import com.wecare.barber.service.payment.PaymentGateway;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class CatalogController {

    private final AdConfigResponse adConfig;
    private final BookingPolicy policy;
    private final boolean paymentsEnabled;

    public CatalogController(BookingPolicy policy, ObjectProvider<PaymentGateway> gateway,
                             @Value("${app.ads.enabled:true}") boolean enabled,
                             @Value("${app.ads.android-banner-id:}") String androidBanner,
                             @Value("${app.ads.android-interstitial-id:}") String androidInterstitial,
                             @Value("${app.ads.ios-banner-id:}") String iosBanner,
                             @Value("${app.ads.ios-interstitial-id:}") String iosInterstitial,
                             @Value("${app.ads.interstitial-every-n-searches:5}") int everyN) {
        this.adConfig = new AdConfigResponse(enabled, androidBanner, androidInterstitial, iosBanner,
                iosInterstitial, everyN);
        this.policy = policy;
        this.paymentsEnabled = gateway.getIfAvailable() != null;
    }

    /** Category list for the filter chips. Optionally only those relevant to MEN or WOMEN shops. */
    @GetMapping("/api/catalog/categories")
    public List<CategoryResponse> categories(@RequestParam(required = false) ShopType audience) {
        return Arrays.stream(ServiceCategory.values())
                .filter(c -> audience == null || audience == ShopType.UNISEX
                        || c.getAudience() == audience || c.getAudience() == ShopType.UNISEX)
                .map(CategoryResponse::of)
                .toList();
    }

    /** Market settings: currency, phone prefix, default map location. */
    @GetMapping("/api/config/app")
    public Map<String, Object> appConfig(@Value("${app.region.country}") String country,
                                         @Value("${app.region.currency}") String currency,
                                         @Value("${app.region.currency-label}") String currencyLabel,
                                         @Value("${app.region.phone-prefix}") String phonePrefix,
                                         @Value("${app.region.time-zone}") String timeZone,
                                         @Value("${app.region.default-city}") String city,
                                         @Value("${app.region.default-lat}") double lat,
                                         @Value("${app.region.default-lng}") double lng,
                                         @Value("${app.payments.provider:none}") String paymentProvider,
                                         @Value("${app.show-demo-accounts:false}") boolean showDemoAccounts) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("country", country);
        m.put("currency", currency);
        m.put("currencyLabel", currencyLabel);
        m.put("phonePrefix", phonePrefix);
        m.put("timeZone", timeZone);
        m.put("defaultCity", city);
        m.put("defaultLat", lat);
        m.put("defaultLng", lng);
        m.put("defaultLanguage", "en");
        m.put("supportedLanguages", List.of("en", "ar"));
        // Return policy: deposit refunded only if cancelled at least this many hours before the booking.
        m.put("freeCancellationHours", policy.freeCancellationHours());
        m.put("depositPercent", policy.depositPercent());
        m.put("depositMin", policy.depositMin());
        m.put("depositMax", policy.depositMax());
        m.put("depositFromTotal", policy.depositFromTotal());
        m.put("paymentsEnabled", paymentsEnabled);
        m.put("paymentProvider", paymentProvider);
        m.put("paymentMethods", Arrays.stream(PaymentMethod.values()).map(Enum::name).toList());
        // The login screen lists the demo logins only when this is on (local development).
        m.put("showDemoAccounts", showDemoAccounts);
        return m;
    }

    /** Brand palette, so the iOS / Android apps share the web theme. */
    @GetMapping("/api/config/theme")
    public Map<String, String> theme() {
        return THEME;
    }

    private static final Map<String, String> THEME = new LinkedHashMap<>();

    static {
        THEME.put("background", "#EEE4DA"); // Creme
        THEME.put("surface", "#D8C4AC");    // Sand
        THEME.put("accent", "#C8A49F");     // Dusty pink
        THEME.put("primary", "#4D0E13");    // Burgundy
        THEME.put("onPrimary", "#EEE4DA");
        THEME.put("text", "#2B0A0D");
        THEME.put("headingFont", "Tenor Sans");
        THEME.put("bodyFont", "Jost");
    }

    /** AdMob unit IDs for the mobile apps. */
    @GetMapping("/api/config/ads")
    public AdConfigResponse ads() {
        return adConfig;
    }
}
