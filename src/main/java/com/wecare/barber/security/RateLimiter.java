package com.wecare.barber.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Counts events per key (an IP address, an account, an email address) in a sliding time window, in memory.
 * One server runs the app, so memory is enough; a restart simply forgets the counts.
 * Switched off with app.rate-limit.enabled=false (the h2 test profile does that, because every test comes from one IP).
 */
@Component
public class RateLimiter {

    /** Above this many keys, keys with no recent events are dropped, so the map can't grow without end. */
    private static final int PRUNE_ABOVE = 20_000;
    private static final Duration LONGEST_WINDOW = Duration.ofDays(1);

    private final Map<String, Deque<Long>> events = new ConcurrentHashMap<>();
    private final Clock clock;
    private final boolean enabled;

    public RateLimiter(Clock clock, @Value("${app.rate-limit.enabled:true}") boolean enabled) {
        this.clock = clock;
        this.enabled = enabled;
    }

    /** Records one event and says whether it is within the limit. An event over the limit is not counted. */
    public boolean tryAcquire(String key, int limit, Duration window) {
        if (!enabled) return true;
        long now = clock.millis();
        Deque<Long> q = events.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            dropOld(q, now - window.toMillis());
            if (q.size() >= limit) return false;
            q.addLast(now);
        }
        pruneIfLarge(now);
        return true;
    }

    /** True when the key already has limit events in the window (nothing is recorded). */
    public boolean isOver(String key, int limit, Duration window) {
        if (!enabled) return false;
        Deque<Long> q = events.get(key);
        if (q == null) return false;
        synchronized (q) {
            dropOld(q, clock.millis() - window.toMillis());
            return q.size() >= limit;
        }
    }

    /** Records an event without checking a limit (for example a wrong password). */
    public void record(String key) {
        if (!enabled) return;
        long now = clock.millis();
        Deque<Long> q = events.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            q.addLast(now);
        }
        pruneIfLarge(now);
    }

    public void reset(String key) {
        events.remove(key);
    }

    private static void dropOld(Deque<Long> q, long cutoff) {
        while (!q.isEmpty() && q.peekFirst() <= cutoff) q.pollFirst();
    }

    private void pruneIfLarge(long now) {
        if (events.size() <= PRUNE_ABOVE) return;
        long cutoff = now - LONGEST_WINDOW.toMillis();
        events.entrySet().removeIf(e -> {
            synchronized (e.getValue()) {
                dropOld(e.getValue(), cutoff);
                return e.getValue().isEmpty();
            }
        });
    }
}
