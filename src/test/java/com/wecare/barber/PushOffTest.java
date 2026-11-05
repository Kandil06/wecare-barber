package com.wecare.barber;

import com.wecare.barber.domain.NotificationType;
import com.wecare.barber.domain.User;
import com.wecare.barber.push.NoopPushSender;
import com.wecare.barber.push.PushSender;
import com.wecare.barber.repo.NotificationRepository;
import com.wecare.barber.repo.UserRepository;
import com.wecare.barber.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/** Without FIREBASE_SERVICE_ACCOUNT_* push is off, and notifications work exactly as before. */
@SpringBootTest
@ActiveProfiles("h2")
class PushOffTest {

    @Autowired PushSender sender;
    @Autowired NotificationService notifications;
    @Autowired NotificationRepository inbox;
    @Autowired UserRepository users;

    @Test
    void noServiceAccount_noopSender_notifyStillSaves() {
        assertThat(sender).isInstanceOf(NoopPushSender.class);
        assertThat(sender.enabled()).isFalse();

        User admin = users.findAll().stream().filter(u -> u.getEmail().equals("admin@wecare.app")).findFirst().orElseThrow();
        long before = inbox.countByRecipientIdAndReadFalse(admin.getId());
        notifications.notify(admin, NotificationType.VERIFICATION_SUBMITTED, "Push Off Owner");
        assertThat(inbox.countByRecipientIdAndReadFalse(admin.getId())).isEqualTo(before + 1);
    }
}
