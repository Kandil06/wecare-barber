package com.wecare.barber.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Turns a map pin (latitude, longitude) into a city, area and street, so the barber sign-up form can fill itself in.
 * Uses OpenStreetMap's free Nominatim service. Its rules for small sites: at most one request per second, a
 * User-Agent that names the app, cache results, and credit OpenStreetMap where the result is shown (the web app does).
 * Any failure (timeout, refused, nothing found) gives an empty result: the barber just types the address.
 */
@Service
public class ReverseGeocoder {

    public record Place(String city, String area, String address) {
        static final Place EMPTY = new Place("", "", "");
        public boolean isEmpty() { return city.isEmpty() && area.isEmpty() && address.isEmpty(); }
    }

    private static final Logger log = LoggerFactory.getLogger(ReverseGeocoder.class);
    private static final int CACHE_SIZE = 1000;
    private static final long MIN_GAP_MS = 1100; // a little over Nominatim's one request per second

    private final HttpClient http;
    private final ObjectMapper mapper;
    private final String baseUrl;
    private final String userAgent;
    private final boolean enabled;
    private final Map<String, Place> cache = new LinkedHashMap<>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Place> e) { return size() > CACHE_SIZE; }
    };
    private long lastCallAt;

    @Autowired
    public ReverseGeocoder(ObjectMapper mapper,
                           @Value("${app.geocode.url:https://nominatim.openstreetmap.org/reverse}") String baseUrl,
                           @Value("${app.geocode.user-agent:WeCareWorkshop/1.0 (+https://wecareworkshop.com)}") String userAgent,
                           @Value("${app.geocode.enabled:true}") boolean enabled) {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build(), mapper, baseUrl, userAgent, enabled);
    }

    ReverseGeocoder(HttpClient http, ObjectMapper mapper, String baseUrl, String userAgent, boolean enabled) {
        this.http = http;
        this.mapper = mapper;
        this.baseUrl = baseUrl;
        this.userAgent = userAgent;
        this.enabled = enabled;
    }

    /** lang is "ar" or "en"; anything else counts as "en". */
    public Place lookup(double lat, double lng, String lang) {
        if (!enabled || !Double.isFinite(lat) || !Double.isFinite(lng) || Math.abs(lat) > 90 || Math.abs(lng) > 180) {
            return Place.EMPTY;
        }
        String language = "ar".equalsIgnoreCase(lang) ? "ar" : "en";
        // About 11 m: close enough for a street, and nearby taps share one lookup.
        String key = String.format(Locale.ROOT, "%.4f,%.4f,%s", lat, lng, language);
        synchronized (cache) {
            Place hit = cache.get(key);
            if (hit != null) return hit;
        }
        Optional<Place> found = fetch(lat, lng, language);
        found.ifPresent(p -> { synchronized (cache) { cache.put(key, p); } });
        return found.orElse(Place.EMPTY);
    }

    private Optional<Place> fetch(double lat, double lng, String language) {
        try {
            if (!waitForTurn()) return Optional.empty();
            URI uri = URI.create(String.format(Locale.ROOT,
                    "%s?format=jsonv2&lat=%.6f&lon=%.6f&zoom=18&addressdetails=1&accept-language=%s",
                    baseUrl, lat, lng, language));
            HttpRequest req = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(6))
                    .header("User-Agent", userAgent)
                    .header("Accept", "application/json")
                    .GET().build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                log.warn("Address lookup answered HTTP {}", res.statusCode());
                return Optional.empty();
            }
            return Optional.of(parse(mapper.readTree(res.body())));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (Exception e) {
            log.warn("Address lookup failed: {}", e.toString());
            return Optional.empty();
        }
    }

    /** Keeps calls at least MIN_GAP_MS apart across the whole server. Gives up rather than queue for long. */
    private boolean waitForTurn() throws InterruptedException {
        long wait;
        synchronized (this) {
            long now = System.currentTimeMillis();
            long next = Math.max(now, lastCallAt + MIN_GAP_MS);
            wait = next - now;
            if (wait > 5000) return false;
            lastCallAt = next;
        }
        if (wait > 0) Thread.sleep(wait);
        return true;
    }

    static Place parse(JsonNode root) {
        JsonNode a = root.path("address");
        if (a.isMissingNode() || a.isEmpty()) return Place.EMPTY;
        String city = first(a, "city", "town", "village", "municipality", "county", "state");
        String area = first(a, "suburb", "neighbourhood", "quarter", "city_district", "district", "hamlet");
        if (area.equals(city)) area = "";
        String street = Stream.of(text(a, "road"), text(a, "house_number"))
                .filter(s -> !s.isEmpty()).collect(Collectors.joining(" "));
        return new Place(city, area, street);
    }

    private static String first(JsonNode a, String... fields) {
        for (String f : fields) {
            String v = text(a, f);
            if (!v.isEmpty()) return v;
        }
        return "";
    }

    private static String text(JsonNode a, String field) {
        String v = a.path(field).asText("").trim();
        return v.length() > 120 ? v.substring(0, 120) : v;
    }
}
