package com.wecare.barber.push;

import com.wecare.barber.domain.NotificationType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class PushMessagesTest {

    final PushMessages messages = new PushMessages("EGP", "ج.م");

    @Test
    void everyTypeHasTextInBothLanguages_withNoPlaceholdersLeft() {
        for (NotificationType type : NotificationType.values()) {
            PushEvent e = new PushEvent(1L, type, 7L, "Nile Cuts", LocalDateTime.of(2026, 11, 6, 10, 0), new BigDecimal("40.00"), "Omar");
            for (String lang : new String[]{"en", "ar", null}) {
                PushMessages.Text t = messages.build(e, lang);
                assertThat(t.title()).as(type + " " + lang).isNotBlank();
                assertThat(t.body()).as(type + " " + lang).isNotBlank().doesNotContain("{");
            }
        }
    }

    @Test
    void fillsShopTimeAndAmount() {
        PushEvent e = new PushEvent(1L, NotificationType.DEPOSIT_DUE, 7L, "Nile Cuts", LocalDateTime.of(2026, 11, 6, 10, 0), new BigDecimal("40.00"), null);
        assertThat(messages.build(e, "en").body()).isEqualTo("Nile Cuts confirmed your booking on Fri 6 Nov, 10:00. Pay the 40 EGP booking fee to secure it.");
        assertThat(messages.build(e, "ar").body()).contains("Nile Cuts").contains("40 ج.م").contains("6/11 10:00");
        // Unknown language: both
        PushMessages.Text both = messages.build(e, null);
        assertThat(both.body()).contains("Pay the 40 EGP").contains("ادفع رسوم الحجز");
    }
}
