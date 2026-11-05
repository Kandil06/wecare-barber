package com.wecare.barber.push;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** FcmPushSender against a fake Google (OAuth + FCM) on localhost. */
class FcmPushSenderTest {

    final ObjectMapper mapper = new ObjectMapper();
    HttpServer server;
    String base;
    final AtomicInteger tokenCalls = new AtomicInteger();
    final List<String> assertions = new CopyOnWriteArrayList<>();
    final List<String> authHeaders = new CopyOnWriteArrayList<>();
    final List<JsonNode> sent = new CopyOnWriteArrayList<>();
    volatile int fcmStatus = 200;
    volatile String fcmBody = "{\"name\":\"projects/wecare-test/messages/1\"}";
    FcmPushSender sender;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/token", ex -> {
            String form = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            for (String kv : form.split("&")) {
                if (kv.startsWith("assertion=")) assertions.add(URLDecoder.decode(kv.substring(10), StandardCharsets.UTF_8));
            }
            int n = tokenCalls.incrementAndGet();
            reply(ex, 200, "{\"access_token\":\"access-" + n + "\",\"expires_in\":3600,\"token_type\":\"Bearer\"}");
        });
        server.createContext("/v1/projects/wecare-test/messages:send", ex -> {
            authHeaders.add(ex.getRequestHeaders().getFirst("Authorization"));
            sent.add(mapper.readTree(ex.getRequestBody().readAllBytes()));
            reply(ex, fcmStatus, fcmBody);
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();

        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        FcmServiceAccount account = FcmServiceAccount.parse(
                FcmServiceAccountTest.serviceAccountJson(gen.generateKeyPair(), base + "/token"), mapper);
        Clock clock = Clock.fixed(Instant.parse("2026-11-05T10:00:00Z"), ZoneOffset.UTC);
        sender = new FcmPushSender(account, HttpClient.newHttpClient(), mapper, clock, base);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static void reply(com.sun.net.httpserver.HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        ex.getResponseBody().write(bytes);
        ex.close();
    }

    private PushSender.PushMessage msg(String token) {
        return new PushSender.PushMessage(token, "Booking confirmed", "Pay the deposit", Map.of("type", "DEPOSIT_DUE", "bookingId", "42"));
    }

    @Test
    void sendsV1Message_andReusesTheAccessToken() {
        assertThat(sender.send(msg("device-1"))).isEqualTo(PushSender.Result.SENT);
        assertThat(sender.send(msg("device-2"))).isEqualTo(PushSender.Result.SENT);

        assertThat(tokenCalls.get()).isEqualTo(1); // cached until a minute before expiry
        assertThat(assertions.get(0).split("\\.")).hasSize(3);
        assertThat(authHeaders).containsOnly("Bearer access-1");

        JsonNode m = sent.get(0).get("message");
        assertThat(m.get("token").asText()).isEqualTo("device-1");
        assertThat(m.get("notification").get("title").asText()).isEqualTo("Booking confirmed");
        assertThat(m.get("data").get("type").asText()).isEqualTo("DEPOSIT_DUE");
        assertThat(m.get("data").get("bookingId").asText()).isEqualTo("42");
    }

    @Test
    void deadTokensAreReportedAsUnregistered_otherErrorsAsFailed() {
        fcmStatus = 404;
        fcmBody = "{\"error\":{\"code\":404,\"status\":\"NOT_FOUND\",\"details\":[{\"errorCode\":\"UNREGISTERED\"}]}}";
        assertThat(sender.send(msg("gone"))).isEqualTo(PushSender.Result.UNREGISTERED);

        fcmStatus = 400;
        fcmBody = "{\"error\":{\"code\":400,\"status\":\"INVALID_ARGUMENT\",\"details\":[{\"@type\":\"type.googleapis.com/google.firebase.fcm.v1.FcmError\",\"errorCode\":\"UNREGISTERED\"}]}}";
        assertThat(sender.send(msg("gone-too"))).isEqualTo(PushSender.Result.UNREGISTERED);

        fcmStatus = 500;
        fcmBody = "{\"error\":{\"code\":500,\"status\":\"INTERNAL\"}}";
        assertThat(sender.send(msg("x"))).isEqualTo(PushSender.Result.FAILED);
    }

    @Test
    void googleUnreachable_isAFailureNotAnException() {
        server.stop(0);
        assertThat(sender.send(msg("x"))).isEqualTo(PushSender.Result.FAILED);
    }
}
