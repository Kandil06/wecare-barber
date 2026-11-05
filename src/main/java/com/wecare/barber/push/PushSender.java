package com.wecare.barber.push;

import java.util.Map;

/**
 * Sends one push notification to one device. {@link FcmPushSender} talks to Firebase Cloud Messaging;
 * {@link NoopPushSender} is used until a Firebase service account is configured.
 */
public interface PushSender {

    enum Result {
        SENT,
        /** The app was uninstalled or the token expired: forget this token. */
        UNREGISTERED,
        /** Anything else (network, quota, bad config). Logged, then ignored. */
        FAILED
    }

    record PushMessage(String token, String title, String body, Map<String, String> data) {
        @Override
        public String toString() { // keeps device tokens out of logs
            return "PushMessage[title=" + title + ", data=" + data + "]";
        }
    }

    /** False for the no-op sender, so nothing is queued or looked up when push is off. */
    boolean enabled();

    Result send(PushMessage message);
}
