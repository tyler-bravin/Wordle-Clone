package dev.tylerbravin.wordle.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.tylerbravin.wordle.config.GameProperties;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Redis-backed {@link GameSessionStore} so a game session survives a backend
 * restart, and (were this ever run with more than one instance) is shared across
 * them rather than living on a single instance's heap.
 */
@Component
class RedisGameSessionStore implements GameSessionStore {

    private static final String KEY_PREFIX = "wordle:game:";

    private static final RedisScript<Boolean> REPLACE = RedisScript.of("""
            local current = redis.call('GET', KEYS[1])
            if not current or #cjson.decode(current).guesses ~= tonumber(ARGV[1]) then return false end
            redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
            return true
            """, Boolean.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final GameProperties properties;

    RedisGameSessionStore(StringRedisTemplate redis, ObjectMapper objectMapper, GameProperties properties) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    @Override
    public void save(GameSession session) {
        redis.opsForValue().set(KEY_PREFIX + session.id(), writeJson(session), properties.sessionTtl());
    }

    @Override
    public boolean replace(GameSession updated, int expectedGuesses) {
        return Boolean.TRUE.equals(redis.execute(REPLACE, List.of(KEY_PREFIX + updated.id()),
                String.valueOf(expectedGuesses), writeJson(updated), String.valueOf(properties.sessionTtl().toMillis())));
    }

    @Override
    public Optional<GameSession> find(UUID gameId) {
        String json = redis.opsForValue().get(KEY_PREFIX + gameId);
        return json == null ? Optional.empty() : Optional.of(readJson(json));
    }

    private String writeJson(GameSession session) {
        try {
            return objectMapper.writeValueAsString(session);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize game session " + session.id(), e);
        }
    }

    private GameSession readJson(String json) {
        try {
            return objectMapper.readValue(json, GameSession.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to deserialize game session", e);
        }
    }
}
