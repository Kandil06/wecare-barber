package com.wecare.barber.push;

import com.wecare.barber.domain.DeviceToken;
import com.wecare.barber.repo.DeviceTokenRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sends the push for a notification once its transaction has committed (so a rolled-back booking never pings a
 * phone), on a small background pool (so a slow Google never slows the request). Every error is caught and
 * logged as a warning; the in-app inbox already has the notification either way.
 */
@Component
public class PushDispatcher {

    private static final Logger log = LoggerFactory.getLogger(PushDispatcher.class);

    private final PushSender sender;
    private final DeviceTokenRepository tokens;
    private final PushMessages messages;
    private final ThreadPoolExecutor executor;

    public PushDispatcher(PushSender sender, DeviceTokenRepository tokens, PushMessages messages) {
        this.sender = sender;
        this.tokens = tokens;
        this.messages = messages;
        AtomicInteger n = new AtomicInteger();
        this.executor = new ThreadPoolExecutor(2, 2, 60, TimeUnit.SECONDS, new ArrayBlockingQueue<>(1000), r -> {
            Thread t = new Thread(r, "push-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        this.executor.allowCoreThreadTimeOut(true);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onNotification(PushEvent event) {
        if (!sender.enabled()) return; // push off: nothing to look up or send
        try {
            executor.execute(() -> deliver(event));
        } catch (RejectedExecutionException e) {
            log.warn("Push queue full, skipped a {} push to user {}", event.type(), event.recipientId());
        }
    }

    /** Sends to every device of the recipient. Package-private so tests can call it directly. */
    void deliver(PushEvent event) {
        try {
            List<DeviceToken> devices = tokens.findByUserId(event.recipientId());
            for (DeviceToken d : devices) {
                try {
                    PushMessages.Text text = messages.build(event, d.getLanguage());
                    PushSender.Result result = sender.send(new PushSender.PushMessage(d.getToken(), text.title(), text.body(), data(event)));
                    if (result == PushSender.Result.UNREGISTERED) {
                        tokens.deleteByTokenValue(d.getToken());
                        log.info("Removed an expired push token of user {}", event.recipientId());
                    }
                } catch (Exception e) {
                    log.warn("Push to a device of user {} failed: {}", event.recipientId(), e.toString());
                }
            }
        } catch (Exception e) {
            log.warn("Push to user {} failed: {}", event.recipientId(), e.toString());
        }
    }

    /** For tap handling in the app: which screen to open. */
    static Map<String, String> data(PushEvent event) {
        Map<String, String> data = new LinkedHashMap<>();
        data.put("type", event.type().name());
        if (event.bookingId() != null) data.put("bookingId", event.bookingId().toString());
        return data;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }
}
