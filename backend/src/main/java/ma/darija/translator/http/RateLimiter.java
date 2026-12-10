package ma.darija.translator.http;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Simple fixed-window, per-user rate limiter. Good enough for a single-node demo service; use a shared store (Redis)
 * when scaling horizontally.
 */
public final class RateLimiter {

    private final int limitPerMinute;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimiter(int limitPerMinute) {
        this.limitPerMinute = Math.max(0, limitPerMinute);
    }

    public Decision check(String key) {
        if (limitPerMinute <= 0) {
            return new Decision(true, -1, 0);
        }
        long currentMinute = System.currentTimeMillis() / 60_000L;
        Window window = windows.compute(key, (ignored, existing) ->
                existing == null || existing.minute != currentMinute
                        ? new Window(currentMinute)
                        : existing);
        synchronized (window) {
            if (window.count >= limitPerMinute) {
                long secondsLeft = 60 - (System.currentTimeMillis() / 1000L % 60);
                return new Decision(false, 0, Math.max(1, secondsLeft));
            }
            window.count++;
            return new Decision(true, limitPerMinute - window.count, 0);
        }
    }

    public int limitPerMinute() {
        return limitPerMinute;
    }

    public void cleanup() {
        long currentMinute = System.currentTimeMillis() / 60_000L;
        if (windows.size() > 10_000) {
            windows.entrySet().removeIf(entry -> entry.getValue().minute < currentMinute - 1);
        }
    }

    public record Decision(boolean allowed, int remaining, long retryAfterSeconds) {
    }

    private static final class Window {
        private final long minute;
        private int count;

        private Window(long minute) {
            this.minute = minute;
        }
    }
}
