package com.example.jwtauth.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class RateLimitingFilter extends OncePerRequestFilter {
    private final RateLimitProperties properties;
    private final Map<String, Window> loginWindows = new ConcurrentHashMap<>();
    private final Map<String, Window> registerWindows = new ConcurrentHashMap<>();

    public RateLimitingFilter(RateLimitProperties properties) {
        this.properties = properties;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!properties.enabled()) return true;
        String path = request.getRequestURI();
        String method = request.getMethod();
        return !"POST".equalsIgnoreCase(method)
                || (!"/api/auth/login".equals(path) && !"/api/auth/register".equals(path));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        boolean login = "/api/auth/login".equals(request.getRequestURI());
        int limit = login ? properties.loginLimit() : properties.registerLimit();
        int windowSeconds = login ? properties.loginWindowSeconds() : properties.registerWindowSeconds();
        Map<String, Window> windows = login ? loginWindows : registerWindows;
        String key = request.getRemoteAddr();
        WindowResult result = consume(windows, key, limit, windowSeconds);

        response.setHeader("X-RateLimit-Limit", Integer.toString(limit));
        response.setHeader("X-RateLimit-Remaining", Integer.toString(result.remaining()));
        response.setHeader("X-RateLimit-Reset", Long.toString(result.resetEpochSeconds()));

        if (!result.allowed()) {
            long retryAfter = Math.max(1, result.resetEpochSeconds() - Instant.now().getEpochSecond());
            response.setHeader("Retry-After", Long.toString(retryAfter));
            response.setStatus(429);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write("{\"error\":\"Too many requests\"}");
            return;
        }
        filterChain.doFilter(request, response);
    }

    private WindowResult consume(Map<String, Window> windows, String key, int limit, int windowSeconds) {
        Window window = windows.computeIfAbsent(key, ignored ->
                new Window(limit, Instant.now().getEpochSecond() + windowSeconds));
        synchronized (window) {
            long now = Instant.now().getEpochSecond();
            if (now >= window.resetEpochSeconds) {
                window.remaining = limit - 1;
                window.resetEpochSeconds = now + windowSeconds;
                return new WindowResult(true, window.remaining, window.resetEpochSeconds);
            }
            if (window.remaining <= 0) {
                return new WindowResult(false, 0, window.resetEpochSeconds);
            }
            window.remaining--;
            return new WindowResult(true, window.remaining, window.resetEpochSeconds);
        }
    }

    private static final class Window {
        private int remaining;
        private long resetEpochSeconds;

        private Window(int limit, long resetEpochSeconds) {
            this.remaining = limit;
            this.resetEpochSeconds = resetEpochSeconds;
        }
    }

    private record WindowResult(boolean allowed, int remaining, long resetEpochSeconds) {}
}
