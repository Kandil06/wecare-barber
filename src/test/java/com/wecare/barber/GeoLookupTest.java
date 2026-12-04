package com.wecare.barber;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "Use my current location" address lookup, against a fake Nominatim server (never the real one). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class GeoLookupTest {

    static final List<String> calls = new CopyOnWriteArrayList<>();
    static final HttpServer fake = start();

    static HttpServer start() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            s.createContext("/reverse", ex -> {
                String q = ex.getRequestURI().getQuery();
                calls.add(q + " UA=" + ex.getRequestHeaders().getFirst("User-Agent"));
                String body;
                int code = 200;
                if (q.contains("lat=1.000000")) { code = 503; body = "busy"; }
                else if (q.contains("accept-language=ar")) body = """
                        {"address":{"road":"شارع 26 يوليو","house_number":"12","suburb":"الزمالك","city":"القاهرة","state":"محافظة القاهرة"}}""";
                else body = """
                        {"address":{"road":"26th of July Street","suburb":"Zamalek","city":"Cairo","state":"Cairo Governorate"}}""";
                byte[] b = body.getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
                ex.sendResponseHeaders(code, b.length);
                ex.getResponseBody().write(b);
                ex.close();
            });
            s.start();
            return s;
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("app.geocode.enabled", () -> "true");
        r.add("app.geocode.url", () -> "http://127.0.0.1:" + fake.getAddress().getPort() + "/reverse");
    }

    @AfterAll
    static void stop() { fake.stop(0); }

    @Autowired
    MockMvc mvc;

    @Test
    void arabicPin_givesArabicCityAreaAndStreet_withoutLogin() throws Exception {
        mvc.perform(get("/api/geo/reverse").param("lat", "30.0626").param("lng", "31.2197").param("lang", "ar"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.city").value("القاهرة"))
                .andExpect(jsonPath("$.area").value("الزمالك"))
                .andExpect(jsonPath("$.address").value("شارع 26 يوليو 12"));
        assertThat(calls).anyMatch(c -> c.contains("accept-language=ar") && c.contains("UA=WeCareWorkshop/"));
    }

    @Test
    void englishPin_isCached() throws Exception {
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/api/geo/reverse").param("lat", "30.05").param("lng", "31.23").param("lang", "en"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.city").value("Cairo"))
                    .andExpect(jsonPath("$.area").value("Zamalek"))
                    .andExpect(jsonPath("$.address").value("26th of July Street"));
        }
        assertThat(calls.stream().filter(c -> c.contains("lat=30.050000") && c.contains("accept-language=en"))).hasSize(1);
    }

    @Test
    void serviceDown_givesEmptyFields_notAnError() throws Exception {
        mvc.perform(get("/api/geo/reverse").param("lat", "1").param("lng", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.city").value(""))
                .andExpect(jsonPath("$.address").value(""));
    }

    @Test
    void impossibleCoordinates_areNotLookedUp() throws Exception {
        int before = calls.size();
        mvc.perform(get("/api/geo/reverse").param("lat", "999").param("lng", "31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.city").value(""));
        assertThat(calls).hasSize(before);
    }
}
