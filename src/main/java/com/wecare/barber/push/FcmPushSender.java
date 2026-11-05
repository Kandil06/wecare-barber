package com.wecare.barber.push;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Firebase Cloud Messaging HTTP v1. Gets an OAuth access token from the service account (cached until a minute
 * before it expires), then posts one message per device token. Works for Android and, once the APNs key is
 * uploaded in Firebase, for iOS.
 */
public class FcmPushSender implements PushSender {

    static final String FCM_BASE_URL = "https://fcm.googleapis.com";
    private static final Duration REFRESH_EARLY = Duration.ofMinutes(1);
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    private static final Logger log = LoggerFactory.getLogger(FcmPushSender.class);

    private final FcmServiceAccount account;
    private final HttpClient http;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final String fcmBaseUrl;

    private String accessToken;
    private Instant accessTokenExpires = Instant.EPOCH;

    public FcmPushSender(FcmServiceAccount account, ObjectMapper mapper, Clock clock) {
        this(account, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(), mapper, clock, FCM_BASE_URL);
    }

    FcmPushSender(FcmServiceAccount account, HttpClient http, ObjectMapper mapper, Clock clock, String fcmBaseUrl) {
        this.account = account;
        this.http = http;
        this.mapper = mapper;
        this.clock = clock;
        this.fcmBaseUrl = fcmBaseUrl;
    }

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public Result send(PushMessage message) {
        try {
            HttpResponse<String> res = post(message);
            if (res.statusCode() == 401) { // token revoked early: get a new one and try once more
                forgetAccessToken();
                res = post(message);
            }
            if (res.statusCode() / 100 == 2) return Result.SENT;
            if (isUnregistered(res)) return Result.UNREGISTERED;
            log.warn("FCM refused a push ({}): {}", res.statusCode(), errorStatus(res.body()));
            return Result.FAILED;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.FAILED;
        } catch (Exception e) {
            log.warn("FCM push failed: {}", e.toString());
            return Result.FAILED;
        }
    }

    private HttpResponse<String> post(PushMessage message) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(fcmBaseUrl + "/v1/projects/" + account.projectId() + "/messages:send"))
                .timeout(TIMEOUT)
                .header("Authorization", "Bearer " + accessToken())
                .header("Content-Type", "application/json; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body(message)), StandardCharsets.UTF_8))
                .build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    /** The JSON FCM expects. Data values must all be strings. */
    static Map<String, Object> body(PushMessage m) {
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("token", m.token());
        msg.put("notification", Map.of("title", m.title(), "body", m.body()));
        if (m.data() != null && !m.data().isEmpty()) msg.put("data", m.data());
        msg.put("android", Map.of("priority", "high", "notification", Map.of("sound", "default")));
        msg.put("apns", Map.of("payload", Map.of("aps", Map.of("sound", "default"))));
        return Map.of("message", msg);
    }

    /** 404 NOT_FOUND or errorCode UNREGISTERED: the token is dead. */
    private boolean isUnregistered(HttpResponse<String> res) {
        if (res.statusCode() == 404) return true;
        String body = res.body() == null ? "" : res.body();
        return body.contains("\"UNREGISTERED\"");
    }

    private String errorStatus(String body) {
        try {
            JsonNode err = mapper.readTree(body).path("error");
            return err.path("status").asText("") + " " + err.path("message").asText("");
        } catch (Exception e) {
            return "(no details)";
        }
    }

    synchronized String accessToken() throws IOException, InterruptedException {
        Instant now = clock.instant();
        if (accessToken != null && now.isBefore(accessTokenExpires.minus(REFRESH_EARLY))) return accessToken;
        String form = "grant_type=" + URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", StandardCharsets.UTF_8)
                + "&assertion=" + URLEncoder.encode(account.signedJwt(now, mapper), StandardCharsets.UTF_8);
        HttpRequest req = HttpRequest.newBuilder(URI.create(account.tokenUri()))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (res.statusCode() != 200) {
            // Google's error body says what's wrong (e.g. invalid_grant) without echoing the key.
            throw new IOException("Google OAuth token request failed (" + res.statusCode() + "): " + oauthError(res.body()));
        }
        JsonNode json = mapper.readTree(res.body());
        String token = json.path("access_token").asText("");
        if (token.isEmpty()) throw new IOException("Google OAuth response had no access_token");
        accessToken = token;
        accessTokenExpires = now.plusSeconds(json.path("expires_in").asLong(3600));
        return accessToken;
    }

    private String oauthError(String body) {
        try {
            JsonNode json = mapper.readTree(body);
            return json.path("error").asText("") + " " + json.path("error_description").asText("");
        } catch (Exception e) {
            return "(no details)";
        }
    }

    synchronized void forgetAccessToken() {
        accessToken = null;
        accessTokenExpires = Instant.EPOCH;
    }
}
