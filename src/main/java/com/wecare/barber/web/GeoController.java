package com.wecare.barber.web;

import com.wecare.barber.security.AuthRateLimitFilter;
import com.wecare.barber.security.RateLimiter;
import com.wecare.barber.service.ReverseGeocoder;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

/** Address for a map pin, used by "Use my current location" on the barber sign-up form. Open to everyone. */
@RestController
public class GeoController {

    private static final int PER_IP_LIMIT = 30;
    private static final Duration PER_IP_WINDOW = Duration.ofMinutes(10);

    private final ReverseGeocoder geocoder;
    private final RateLimiter limiter;

    public GeoController(ReverseGeocoder geocoder, RateLimiter limiter) {
        this.geocoder = geocoder;
        this.limiter = limiter;
    }

    @GetMapping("/api/geo/reverse")
    public ReverseGeocoder.Place reverse(@RequestParam double lat, @RequestParam double lng,
                                         @RequestParam(defaultValue = "en") String lang, HttpServletRequest request) {
        if (!limiter.tryAcquire("ip-geo:" + AuthRateLimitFilter.clientIp(request), PER_IP_LIMIT, PER_IP_WINDOW)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many address lookups. Please type the address.");
        }
        return geocoder.lookup(lat, lng, lang);
    }
}
