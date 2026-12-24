package com.oryavena.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fixed-window per-address limit on unauthenticated endpoints. In-memory, so it covers a single instance;
 * move to Redis before running more than one. Emergency information is deliberately never limited.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {
    private static final int PER_MINUTE = 30;
    private final Map<String, int[]> counts = new ConcurrentHashMap<>();
    private volatile long window;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        String p = req.getRequestURI();
        return !(p.startsWith("/api/v1/auth/") || p.startsWith("/api/v1/public/emergency-card")
                || p.startsWith("/api/v1/public/search/") || p.startsWith("/api/v1/public/prescriptions/") || p.startsWith("/api/v1/public/payments/webhook")
                || p.equals("/api/v1/public/ambulance/requests"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        long now = System.currentTimeMillis() / 60_000;
        if (now != window) {
            window = now;
            counts.clear();
        }
        int[] count = counts.compute(req.getRemoteAddr(), (k, v) -> {
            int[] c = v == null ? new int[1] : v;
            c[0]++;
            return c;
        });
        if (count[0] > PER_MINUTE) {
            res.setStatus(429);
            res.setHeader("Retry-After", "60");
            res.setContentType("application/problem+json");
            res.getWriter().write("{\"status\":429,\"code\":\"RATE_LIMITED\",\"detail\":\"Too many attempts.\","
                    + "\"nextAction\":\"Wait a minute and try again.\"}");
            return;
        }
        chain.doFilter(req, res);
    }
}
