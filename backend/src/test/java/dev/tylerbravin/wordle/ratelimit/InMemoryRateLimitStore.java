package dev.tylerbravin.wordle.ratelimit;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * Test double for {@link RateLimitStore}. Keys never expire here - the limiter
 * puts the window index in the key, so a new window gets a fresh counter anyway.
 */
class InMemoryRateLimitStore implements RateLimitStore {

    private final Map<String, Long> counters = new HashMap<>();
    boolean failing;

    @Override
    public long increment(String key, Duration ttl) {
        if (failing) {
            throw new IllegalStateException("store down");
        }
        return counters.merge(key, 1L, Long::sum);
    }
}
