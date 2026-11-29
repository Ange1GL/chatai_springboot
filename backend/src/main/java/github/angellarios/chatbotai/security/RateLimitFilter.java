package github.angellarios.chatbotai.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * RN-50: a per-IP limit on /auth/*. A fixed one-minute window held in memory (no Redis; with several instances
 * each one counts on its own, which is fine for a brute-force brake). 0 requests per minute switches it off.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private final int limitPerMinute;
    private final Cache<String, AtomicInteger> windows = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(1))
            .maximumSize(100_000)
            .build();

    public RateLimitFilter(int limitPerMinute) {
        this.limitPerMinute = limitPerMinute;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return limitPerMinute <= 0 || !request.getRequestURI().startsWith("/auth/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        int used = windows.get(request.getRemoteAddr(), key -> new AtomicInteger()).incrementAndGet();
        if (used > limitPerMinute) {
            response.setHeader("Retry-After", "60");
            SecurityProblemHandler.write(response, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many requests");
            return;
        }
        chain.doFilter(request, response);
    }
}
