package com.wecare.barber.push;

import com.wecare.barber.domain.NotificationType;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class NudgeMessagesTest {

    final PushMessages messages = new PushMessages("EGP", "ج.م");

    @Test
    void rotatesThroughEveryMessage_beforeRepeatingOne() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < NudgeMessages.RETURNING.size(); i++) seen.add(NudgeMessages.pick(true, 5 + i).key());
        assertThat(seen).hasSize(NudgeMessages.RETURNING.size());
        assertThat(NudgeMessages.pick(true, 3).key()).isNotEqualTo(NudgeMessages.pick(true, 4).key());
        assertThat(NudgeMessages.pick(false, -1).key()).startsWith("F"); // never throws
    }

    @Test
    void unknownKeysFallBackToTheFirstMessageOfTheirKind() {
        assertThat(NudgeMessages.byKey("R99").key()).isEqualTo("R0");
        assertThat(NudgeMessages.byKey("F99").key()).isEqualTo("F0");
        assertThat(NudgeMessages.byKey(null).key()).isEqualTo("R0");
    }

    @Test
    void pushNamesTheLastShop_inTheDevicesLanguage() {
        PushEvent e = new PushEvent(1L, NotificationType.BOOKING_NUDGE, 7L, "Nile Cuts", null, null, "R4");
        assertThat(messages.build(e, "en").body()).isEqualTo("Nile Cuts has free slots this week. Grab one in a few taps.");
        assertThat(messages.build(e, "ar").body()).startsWith("Nile Cuts عنده مواعيد فاضية");
        for (NudgeMessages.Message m : NudgeMessages.all()) {
            for (String lang : new String[]{"en", "ar", null}) {
                PushMessages.Text t = messages.build(new PushEvent(1L, NotificationType.BOOKING_NUDGE, 7L, "Nile Cuts", null, null, m.key()), lang);
                assertThat(t.title()).as(m.key()).isNotBlank().doesNotContain("{");
                assertThat(t.body()).as(m.key()).isNotBlank().doesNotContain("{");
            }
        }
    }

    /** The in-app inbox (static/i18n.js) shows "title. body" for each message; it must match the push text. */
    @Test
    void inboxTextsInI18nMatchThePushTexts() throws Exception {
        String i18n = Files.readString(Path.of("src/main/resources/static/i18n.js"), StandardCharsets.UTF_8);
        int arabicStart = i18n.indexOf("n_DEPOSIT_DUE: \"أكّد");
        assertThat(arabicStart).isPositive();
        String en = i18n.substring(0, arabicStart), ar = i18n.substring(arabicStart);
        for (NudgeMessages.Message m : NudgeMessages.all()) {
            String key = "n_BOOKING_NUDGE_" + m.key() + ": ";
            assertThat(en).as(m.key() + " en").contains(key + quote(join(m.titleEn(), m.bodyEn())));
            assertThat(ar).as(m.key() + " ar").contains(key + quote(join(m.titleAr(), m.bodyAr())));
        }
    }

    private static String join(String title, String body) {
        return (Character.isLetter(title.codePointAt(title.length() - 1)) ? title + "." : title) + " " + body;
    }

    private static String quote(String s) {
        return "\"" + s.replace("\"", "\\\"") + "\"";
    }
}
