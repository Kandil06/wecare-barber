package com.wecare.barber.push;

import com.wecare.barber.domain.DeviceToken;
import com.wecare.barber.domain.User;
import com.wecare.barber.repo.DeviceTokenRepository;
import com.wecare.barber.repo.UserRepository;
import com.wecare.barber.security.AuthUser;
import com.wecare.barber.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The phones a user gets pushes on. The app registers its FCM token after login and removes it on logout. */
@Service
@Transactional
public class DeviceTokenService {

    private static final Set<String> PLATFORMS = Set.of("android", "ios", "web");
    private static final Set<String> LANGUAGES = Set.of("en", "ar");
    /** Old phones nobody logs out of pile up otherwise; the least recently seen go first. */
    static final int MAX_DEVICES_PER_USER = 10;

    private final DeviceTokenRepository tokens;
    private final UserRepository users;
    private final Clock clock;

    public DeviceTokenService(DeviceTokenRepository tokens, UserRepository users, Clock clock) {
        this.tokens = tokens;
        this.users = users;
        this.clock = clock;
    }

    /**
     * Adds the token for the caller or refreshes it. A token already registered to someone else moves to the
     * caller: it's the same phone, and only the account logged in on it now should get its pushes.
     */
    public void register(AuthUser caller, String token, String platform, String language) {
        String t = cleanToken(token);
        String p = platform == null ? "" : platform.trim().toLowerCase(Locale.ROOT);
        if (!PLATFORMS.contains(p)) throw ApiException.badRequest("platform must be android, ios or web");
        String lang = language == null ? null : language.trim().toLowerCase(Locale.ROOT);
        if (lang != null && !LANGUAGES.contains(lang)) lang = null;

        User me = users.getReferenceById(caller.id());
        Instant now = Instant.now(clock);
        DeviceToken device = tokens.findByToken(t).orElse(null);
        if (device == null) {
            device = tokens.save(new DeviceToken(me, t, p, lang));
        } else {
            device.setUser(me);
            device.setPlatform(p);
            device.setLanguage(lang);
        }
        device.setLastSeenAt(now);

        List<DeviceToken> mine = tokens.findByUserId(caller.id());
        if (mine.size() > MAX_DEVICES_PER_USER) {
            mine.stream().sorted(Comparator.comparing(DeviceToken::getLastSeenAt))
                    .limit(mine.size() - MAX_DEVICES_PER_USER)
                    .forEach(tokens::delete);
        }
    }

    /** Logout. Only the caller's own token is removed; anything else is silently ignored. */
    public void unregister(AuthUser caller, String token) {
        tokens.deleteByTokenAndUser(cleanToken(token), caller.id());
    }

    private static String cleanToken(String token) {
        String t = token == null ? "" : token.trim();
        if (t.isEmpty()) throw ApiException.badRequest("token is required");
        if (t.length() > DeviceToken.MAX_TOKEN_LENGTH) throw ApiException.badRequest("token is too long");
        return t;
    }
}
