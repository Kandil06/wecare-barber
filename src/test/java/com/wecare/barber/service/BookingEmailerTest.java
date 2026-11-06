package com.wecare.barber.service;

import com.wecare.barber.domain.NotificationType;
import com.wecare.barber.push.PushEvent;
import com.wecare.barber.push.PushMessages;
import org.junit.jupiter.api.Test;
import org.springframework.mail.SimpleMailMessage;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class BookingEmailerTest {

    final BookingEmailer emailer = new BookingEmailer(null, null, new PushMessages("EGP", "ج.م"),
            "smtp.example.com", "We Care <noreply@wecareworkshop.com>", true);

    @Test
    void reminderEmailHasArabicAndEnglishText() {
        PushEvent e = new PushEvent(1L, NotificationType.BOOKING_REMINDER, 7L, "Nile Cuts",
                LocalDateTime.of(2026, 11, 6, 10, 0), null, null);
        SimpleMailMessage m = emailer.message("c@test.com", e);
        assertThat(m.getTo()).containsExactly("c@test.com");
        assertThat(m.getSubject()).contains("Appointment reminder").contains("تذكير بموعدك");
        assertThat(m.getText()).contains("Your appointment at Nile Cuts is on Fri 6 Nov, 10:00.").contains("موعدك في Nile Cuts");
    }

    @Test
    void onlyBookingTypesAreEmailed() {
        assertThat(BookingEmailer.EMAILED).contains(NotificationType.BOOKING_CONFIRMED, NotificationType.NEW_BOOKING,
                NotificationType.BOOKING_REMINDER).doesNotContain(NotificationType.VERIFICATION_SUBMITTED,
                NotificationType.REVIEW_REQUEST);
    }
}
