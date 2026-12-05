package dev.tylerbravin.wordle.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Map;

/**
 * Binds the {@code wordle.rate-limit.*} properties from {@code application.yml}.
 *
 * @param enabled master switch - when {@code false} every request is allowed
 * @param buckets per-bucket limits, keyed by the bucket names in {@link RateLimitBucket}
 */
@ConfigurationProperties(prefix = "wordle.rate-limit")
public record RateLimitProperties(boolean enabled, Map<String, Limit> buckets) {

    /**
     * @param requests how many requests one client may make per window
     * @param window   length of each fixed window
     */
    public record Limit(int requests, Duration window) {
    }

    /**
     * The configured limit for a bucket, or {@code null} if the bucket isn't
     * configured (which means it's unlimited).
     */
    public Limit limitFor(RateLimitBucket bucket) {
        return buckets == null ? null : buckets.get(bucket.key());
    }
}
