package dev.tylerbravin.wordle.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Applies {@link RateLimiter} to every {@code /api/**} request, keyed by the
 * client's IP address.
 *
 * <p>{@code request.getRemoteAddr()} is the real client IP only because
 * {@code server.forward-headers-strategy: native} is set: Tomcat then takes it
 * from {@code X-Forwarded-For}, but only when the request arrives from a
 * private-network address (i.e. the reverse proxy), and it skips over entries
 * the proxy didn't add - so a client can't dodge the limit by sending its own
 * {@code X-Forwarded-For} header.
 *
 * <p>Spring registers its CORS handling ahead of this interceptor, so a 429
 * still carries the CORS headers the browser needs to read the error message.
 */
@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimiter rateLimiter;

    RateLimitInterceptor(RateLimiter rateLimiter) {
        this.rateLimiter = rateLimiter;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // Never count CORS preflights - the browser sends them on its own, ahead of the real request.
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        RateLimitBucket bucket = RateLimitBucket.forRequest(request.getMethod(), path);
        rateLimiter.check(bucket, request.getRemoteAddr());
        return true;
    }
}
