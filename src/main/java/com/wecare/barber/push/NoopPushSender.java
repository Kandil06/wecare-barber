package com.wecare.barber.push;

/** Push is off (no Firebase service account configured): the in-app inbox still works as before. */
public class NoopPushSender implements PushSender {

    @Override
    public boolean enabled() {
        return false;
    }

    @Override
    public Result send(PushMessage message) {
        return Result.FAILED;
    }
}
