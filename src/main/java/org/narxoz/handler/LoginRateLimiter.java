package org.narxoz.handler;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

@Component
class LoginRateLimiter {
    private static final int MAX_SOURCES = 4096;
    private static final long SECOND = Duration.ofSeconds(1).toNanos();
    private final Map<String, Window> sources = new HashMap<>();
    private final int maxFailures;
    private final long windowNanos;
    private long lastSweep = System.nanoTime();

    LoginRateLimiter(@Value("${app.login.max-failures:10}") int maxFailures,
                     @Value("${app.login.window:PT5M}") Duration window) {
        if (maxFailures < 1 || window.compareTo(Duration.ofSeconds(1)) < 0
                || window.compareTo(Duration.ofDays(1)) > 0) {
            throw new IllegalArgumentException("Login rate limit requires a positive limit and a window from 1 second to 1 day");
        }
        this.maxFailures = maxFailures;
        this.windowNanos = window.toNanos();
    }

    <T> T authenticate(String source, Supplier<T> operation) {
        Window attempt = reserve(source);
        boolean authenticated = false;
        try {
            T result = operation.get();
            authenticated = true;
            return result;
        } finally {
            if (authenticated) {
                release(source, attempt);
            }
        }
    }

    private synchronized Window reserve(String source) {
        long now = System.nanoTime();
        if (now - lastSweep >= windowNanos) {
            sources.values().removeIf(entry -> now - entry.startedAt >= windowNanos);
            lastSweep = now;
        }
        Window entry = sources.get(source);
        if (entry == null || now - entry.startedAt >= windowNanos) {
            if (entry == null && sources.size() >= MAX_SOURCES) {
                throw new Limited(seconds(windowNanos - (now - lastSweep)));
            }
            entry = new Window(now);
            sources.put(source, entry);
        }
        if (entry.attempts >= maxFailures) {
            throw new Limited(seconds(windowNanos - (now - entry.startedAt)));
        }
        entry.attempts++;
        return entry;
    }

    private synchronized void release(String source, Window entry) {
        if (sources.get(source) == entry && --entry.attempts == 0) {
            sources.remove(source);
        }
    }

    private static long seconds(long remaining) {
        return Math.max(1, (remaining + SECOND - 1) / SECOND);
    }

    private static final class Window {
        private final long startedAt;
        private int attempts;

        Window(long startedAt) {
            this.startedAt = startedAt;
        }
    }

    static final class Limited extends RuntimeException {
        private final long retryAfter;

        Limited(long retryAfter) {
            this.retryAfter = retryAfter;
        }

        long retryAfter() {
            return retryAfter;
        }
    }
}
