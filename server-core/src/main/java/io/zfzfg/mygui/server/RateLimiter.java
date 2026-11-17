package io.zfzfg.mygui.server;

import java.util.function.LongSupplier;

/** Token-Bucket: {@code perSecond} Pakete pro Sekunde, kurzzeitig bis {@code burst}. */
public final class RateLimiter {
    private final double perSecond;
    private final double burst;
    private final LongSupplier clock;
    private double tokens;
    private long last;

    public RateLimiter(double perSecond, double burst, LongSupplier clock) {
        this.perSecond = perSecond;
        this.burst = burst;
        this.clock = clock;
        this.tokens = burst;
        this.last = clock.getAsLong();
    }

    public RateLimiter(double perSecond, double burst) {
        this(perSecond, burst, System::currentTimeMillis);
    }

    public synchronized boolean tryAcquire() {
        long now = clock.getAsLong();
        // A step backwards used to subtract a huge debt and lock the player out until it refilled
        if (now >= last) tokens = Math.min(burst, tokens + (now - last) / 1000.0 * perSecond);
        last = now;
        if (tokens < 1) return false;
        tokens -= 1;
        return true;
    }
}
