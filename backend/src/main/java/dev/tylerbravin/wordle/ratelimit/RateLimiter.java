package dev.tylerbravin.wordle.ratelimit;

import dev.tylerbravin.wordle.exception.RateLimitExceededException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Clock;

/**
 * Fixed-window rate limiter: each client gets {@code requests} per
 * {@code window} for each {@link RateLimitBucket}, with the count reset at
 * the start of every window.
 *
 * <p>Fixed windows allow a burst of up to twice the limit across a window
 * boundary. That's an acceptable trade for an API with no accounts - the goal
 * is stopping scripted abuse (flooding Redis with Custom puzzles, or hammering
 * the free dictionary APIs through us), not exact fairness.
 *
 * <p>If the store is unreachable the request is allowed: a Redis hiccup
 * shouldn't turn into every player getting 429s.
 */
@Service
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);
    private static final String KEY_PREFIX = "wordle:ratelimit:";

    private final RateLimitStore store;
    private final RateLimitProperties properties;
    private final Clock clock;

    RateLimiter(RateLimitStore store, RateLimitProperties properties, Clock clock) {
        this.store = store;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Counts one request from {@code clientId} against {@code bucket}.
     *
     * @throws RateLimitExceededException if the client is over the bucket's limit for the current window
     */
    public void check(RateLimitBucket bucket, String clientId) {
        if (!properties.enabled()) {
            return;
        }
        RateLimitProperties.Limit limit = properties.limitFor(bucket);
        if (limit == null) {
            return;
        }

        long windowMillis = limit.window().toMillis();
        long now = clock.millis();
        long windowIndex = now / windowMillis;
        String key = KEY_PREFIX + bucket.key() + ":" + clientId + ":" + windowIndex;

        long count;
        try {
            count = store.increment(key, limit.window());
        } catch (RuntimeException e) {
            log.warn("Rate limit store unavailable, allowing request: {}", e.getMessage());
            return;
        }

        if (count > limit.requests()) {
            long windowEnd = (windowIndex + 1) * windowMillis;
            long retryAfterSeconds = Math.max(1, (windowEnd - now + 999) / 1000);
            throw new RateLimitExceededException(retryAfterSeconds);
        }
    }
}
