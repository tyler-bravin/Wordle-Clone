package dev.tylerbravin.wordle.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.catalina.util.NetMaskSet;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.net.UnknownHostException;

/**
 * Applies {@link RateLimiter} to every {@code /api/**} request, keyed by the
 * client's IP address.
 *
 * <p>With {@code server.forward-headers-strategy: native}, Tomcat sets
 * {@code request.getRemoteAddr()} from {@code X-Forwarded-For} to whoever
 * connected to the reverse proxy. Normally that's Cloudflare, so the client is
 * in {@code CF-Connecting-IP}. The server also answers direct connections, and
 * those could fake that header to dodge the limit, so it's only believed when
 * the connection came from Cloudflare.
 *
 * <p>Spring registers its CORS handling ahead of this interceptor, so a 429
 * still carries the CORS headers the browser needs to read the error message.
 */
@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    /** Cloudflare's published ranges: https://www.cloudflare.com/ips/ */
    private static final NetMaskSet CLOUDFLARE = new NetMaskSet();

    static {
        CLOUDFLARE.addAll("173.245.48.0/20,103.21.244.0/22,103.22.200.0/22,103.31.4.0/22,141.101.64.0/18,"
                + "108.162.192.0/18,190.93.240.0/20,188.114.96.0/20,197.234.240.0/22,198.41.128.0/17,"
                + "162.158.0.0/15,104.16.0.0/13,104.24.0.0/14,172.64.0.0/13,131.0.72.0/22,"
                + "2400:cb00::/32,2606:4700::/32,2803:f800::/32,2405:b500::/32,"
                + "2405:8100::/32,2a06:98c0::/29,2c0f:f248::/32");
    }

    private final RateLimiter rateLimiter;

    RateLimitInterceptor(RateLimiter rateLimiter) {
        this.rateLimiter = rateLimiter;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws UnknownHostException {
        // Never count CORS preflights - the browser sends them on its own, ahead of the real request.
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        RateLimitBucket bucket = RateLimitBucket.forRequest(request.getMethod(), path);
        rateLimiter.check(bucket, clientIp(request));
        return true;
    }

    private static String clientIp(HttpServletRequest request) throws UnknownHostException {
        String connectingIp = request.getHeader("CF-Connecting-IP");
        return connectingIp != null && CLOUDFLARE.contains(request.getRemoteAddr())
                ? connectingIp
                : request.getRemoteAddr();
    }
}
