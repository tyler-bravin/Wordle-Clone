package dev.tylerbravin.wordle.ratelimit;

import java.time.Duration;

/** Atomic per-key counters with expiry, used to count requests per rate-limit window. */
interface RateLimitStore {

    /**
     * Increments the counter at {@code key} and returns its new value. A key
     * that didn't exist starts from zero and expires after {@code ttl}.
     */
    long increment(String key, Duration ttl);
}
