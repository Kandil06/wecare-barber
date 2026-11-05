package com.wecare.barber.web;

import com.wecare.barber.push.DeviceTokenService;
import com.wecare.barber.security.AuthUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** The phone app registers its push token here after login and removes it on logout. */
@RestController
@RequestMapping("/api/push/devices")
public class PushController {

    /** platform: android, ios or web. language: optional "en" / "ar", the app's language on that phone. */
    public record RegisterDeviceRequest(String token, String platform, String language) {
    }

    public record UnregisterDeviceRequest(String token) {
    }

    private final DeviceTokenService devices;

    public PushController(DeviceTokenService devices) {
        this.devices = devices;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void register(@AuthenticationPrincipal AuthUser me, @RequestBody RegisterDeviceRequest req) {
        devices.register(me, req.token(), req.platform(), req.language());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unregister(@AuthenticationPrincipal AuthUser me, @RequestBody UnregisterDeviceRequest req) {
        devices.unregister(me, req.token());
    }
}
