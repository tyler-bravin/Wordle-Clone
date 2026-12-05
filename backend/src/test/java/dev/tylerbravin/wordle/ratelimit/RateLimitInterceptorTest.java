package dev.tylerbravin.wordle.ratelimit;

import dev.tylerbravin.wordle.exception.RateLimitExceededException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RateLimitInterceptorTest {

    private final RateLimitInterceptor interceptor = new RateLimitInterceptor(new RateLimiter(
            new InMemoryRateLimitStore(),
            new RateLimitProperties(true, Map.of("create-custom", new RateLimitProperties.Limit(1, Duration.ofHours(1)))),
            Clock.systemUTC()
    ));

    private static MockHttpServletRequest request(String method, String path, String ip) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setRemoteAddr(ip);
        return request;
    }

    @Test
    void routesRequestsToTheRightBucket() {
        assertThat(RateLimitBucket.forRequest("POST", "/api/custom")).isEqualTo(RateLimitBucket.CREATE_CUSTOM);
        assertThat(RateLimitBucket.forRequest("POST", "/api/custom/3f2b/start")).isEqualTo(RateLimitBucket.GAME);
        assertThat(RateLimitBucket.forRequest("GET", "/api/dictionary/crane")).isEqualTo(RateLimitBucket.DICTIONARY);
        assertThat(RateLimitBucket.forRequest("POST", "/api/game/3f2b/guess")).isEqualTo(RateLimitBucket.GAME);
    }

    @Test
    void rejectsOnceTheClientIsOverTheLimit() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertThat(interceptor.preHandle(request("POST", "/api/custom", "203.0.113.7"), response, null)).isTrue();

        assertThatThrownBy(() -> interceptor.preHandle(request("POST", "/api/custom", "203.0.113.7"), response, null))
                .isInstanceOf(RateLimitExceededException.class);
    }

    @Test
    void neverCountsCorsPreflights() {
        assertThatCode(() -> {
            for (int i = 0; i < 10; i++) {
                interceptor.preHandle(request("OPTIONS", "/api/custom", "203.0.113.7"), new MockHttpServletResponse(), null);
            }
            interceptor.preHandle(request("POST", "/api/custom", "203.0.113.7"), new MockHttpServletResponse(), null);
        }).doesNotThrowAnyException();
    }
}
