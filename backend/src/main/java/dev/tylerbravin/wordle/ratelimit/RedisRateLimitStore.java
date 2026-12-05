package dev.tylerbravin.wordle.ratelimit;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Redis-backed {@link RateLimitStore}. Counting in Redis rather than in-process
 * means the limit holds across a restart and stays correct if the backend is
 * ever scaled to more than one instance.
 */
@Component
class RedisRateLimitStore implements RateLimitStore {

    private final StringRedisTemplate redis;

    RedisRateLimitStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public long increment(String key, Duration ttl) {
        Long count = redis.opsForValue().increment(key);
        long value = count == null ? 1 : count;
        // Only the request that created the key sets its expiry, so the window
        // isn't extended by every later request inside it.
        if (value == 1) {
            redis.expire(key, ttl);
        }
        return value;
    }
}
