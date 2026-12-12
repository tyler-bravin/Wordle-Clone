package dev.tylerbravin.wordle.service;

import dev.tylerbravin.wordle.config.GameProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Redis-backed {@link EndlessBagStore} so a player's shuffle-bag order (and with
 * it, the no-repeat guarantee) survives a backend restart instead of silently
 * resetting.
 */
@Component
class RedisEndlessBagStore implements EndlessBagStore {

    // Not "wordle:bag:", which held whole word lists until they expire.
    private static final String KEY_PREFIX = "wordle:endless-bag:";
    private static final String SEED = "seed";
    private static final String DEALT = "dealt";

    private final StringRedisTemplate redis;
    private final GameProperties properties;

    RedisEndlessBagStore(StringRedisTemplate redis, GameProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    @Override
    public void create(UUID playerId, long seed) {
        String key = KEY_PREFIX + playerId;
        redis.opsForHash().putAll(key, Map.of(SEED, String.valueOf(seed), DEALT, "0"));
        redis.expire(key, properties.bagTtl());
    }

    @Override
    public Optional<Bag> find(UUID playerId) {
        Map<Object, Object> bag = redis.opsForHash().entries(KEY_PREFIX + playerId);
        return bag.containsKey(SEED)
                ? Optional.of(new Bag(Long.parseLong((String) bag.get(SEED)), Long.parseLong((String) bag.get(DEALT))))
                : Optional.empty();
    }

    @Override
    public long incrementDealt(UUID playerId) {
        String key = KEY_PREFIX + playerId;
        long dealt = redis.opsForHash().increment(key, DEALT, 1);
        redis.expire(key, properties.bagTtl());
        return dealt;
    }
}
