package dev.tylerbravin.wordle.ratelimit;

import dev.tylerbravin.wordle.exception.RateLimitExceededException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RateLimiterTest {

    private static final String CLIENT = "203.0.113.7";

    private final MutableClock clock = new MutableClock(Instant.parse("2026-01-01T12:00:00Z"));
    private final InMemoryRateLimitStore store = new InMemoryRateLimitStore();

    private RateLimiter limiter(boolean enabled) {
        RateLimitProperties properties = new RateLimitProperties(enabled, Map.of(
                "create-custom", new RateLimitProperties.Limit(3, Duration.ofHours(1)),
                "game", new RateLimitProperties.Limit(5, Duration.ofMinutes(1))
        ));
        return new RateLimiter(store, properties, clock);
    }

    @Test
    void allowsRequestsUpToTheLimitThenRejects() {
        RateLimiter limiter = limiter(true);
        for (int i = 0; i < 3; i++) {
            limiter.check(RateLimitBucket.CREATE_CUSTOM, CLIENT);
        }

        assertThatThrownBy(() -> limiter.check(RateLimitBucket.CREATE_CUSTOM, CLIENT))
                .isInstanceOf(RateLimitExceededException.class);
    }

    @Test
    void retryAfterPointsAtTheStartOfTheNextWindow() {
        RateLimiter limiter = limiter(true);
        clock.advance(Duration.ofSeconds(20)); // 20s into a 1-minute window
        for (int i = 0; i < 5; i++) {
            limiter.check(RateLimitBucket.GAME, CLIENT);
        }

        assertThatThrownBy(() -> limiter.check(RateLimitBucket.GAME, CLIENT))
                .isInstanceOfSatisfying(RateLimitExceededException.class,
                        ex -> assertThat(ex.retryAfterSeconds()).isEqualTo(40));
    }

    @Test
    void messageIsReadableForLongWaits() {
        assertThat(new RateLimitExceededException(40).getMessage()).isEqualTo("Too many requests - try again in 40 seconds.");
        assertThat(new RateLimitExceededException(2958).getMessage()).isEqualTo("Too many requests - try again in 50 minutes.");
    }

    @Test
    void countResetsInTheNextWindow() {
        RateLimiter limiter = limiter(true);
        for (int i = 0; i < 5; i++) {
            limiter.check(RateLimitBucket.GAME, CLIENT);
        }
        clock.advance(Duration.ofMinutes(1));

        assertThatCode(() -> limiter.check(RateLimitBucket.GAME, CLIENT)).doesNotThrowAnyException();
    }

    @Test
    void bucketsAndClientsAreCountedSeparately() {
        RateLimiter limiter = limiter(true);
        for (int i = 0; i < 3; i++) {
            limiter.check(RateLimitBucket.CREATE_CUSTOM, CLIENT);
        }

        assertThatCode(() -> limiter.check(RateLimitBucket.GAME, CLIENT))
                .as("using up create-custom must not affect gameplay")
                .doesNotThrowAnyException();
        assertThatCode(() -> limiter.check(RateLimitBucket.CREATE_CUSTOM, "198.51.100.1"))
                .as("another client has its own allowance")
                .doesNotThrowAnyException();
    }

    @Test
    void unconfiguredBucketIsUnlimited() {
        RateLimiter limiter = limiter(true);

        assertThatCode(() -> {
            for (int i = 0; i < 1_000; i++) {
                limiter.check(RateLimitBucket.DICTIONARY, CLIENT);
            }
        }).doesNotThrowAnyException();
    }

    @Test
    void disabledLimiterAllowsEverything() {
        RateLimiter limiter = limiter(false);

        assertThatCode(() -> {
            for (int i = 0; i < 100; i++) {
                limiter.check(RateLimitBucket.CREATE_CUSTOM, CLIENT);
            }
        }).doesNotThrowAnyException();
    }

    @Test
    void storeOutageFailsOpen() {
        RateLimiter limiter = limiter(true);
        store.failing = true;

        assertThatCode(() -> limiter.check(RateLimitBucket.CREATE_CUSTOM, CLIENT)).doesNotThrowAnyException();
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
