package com.wecare.barber.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The web app is served with a Content-Security-Policy (skipped only when the H2 console is on). */
@SpringBootTest(properties = {
        "spring.h2.console.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:securityheaders;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class SecurityHeadersTest {

    @Autowired
    MockMvc mvc;

    @Test
    void pagesCarryContentSecurityPolicy() throws Exception {
        for (String page : new String[]{"/", "/delete-account.html"}) {
            mvc.perform(get(page))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Content-Security-Policy", containsString("script-src 'self'")))
                    .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")));
        }
    }

    @Test
    void deleteAccountScriptIsPublic() throws Exception {
        mvc.perform(get("/delete-account.js")).andExpect(status().isOk());
    }
}
