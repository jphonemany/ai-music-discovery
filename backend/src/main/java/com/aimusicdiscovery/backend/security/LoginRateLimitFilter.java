package com.aimusicdiscovery.backend.security;

import java.io.IOException;
import java.time.Duration;

import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import com.aimusicdiscovery.backend.web.error.ApiError;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Rate-limits GET /api/auth/spotify/login by client IP - a starting point for
 * the "Rate-limit handling" NFR (see docs/security-oauth.md's Stage 13 note),
 * not full project-wide coverage. This endpoint was singled out because it's
 * the only one reachable with zero authentication and zero request body,
 * making it the cheapest to hammer (each hit also writes an OAuthStateStore
 * entry - see that class's javadoc). Other endpoints already require an
 * authenticated session, which is itself a much higher bar than an anonymous
 * GET.
 *
 * 10 requests/minute per IP - generous enough for a real user retrying a
 * failed login a few times, low enough to blunt a sustained flood.
 */
public class LoginRateLimitFilter extends OncePerRequestFilter {

    private static final int MAX_REQUESTS_PER_MINUTE = 10;

    private final RateLimiter rateLimiter = new RateLimiter(MAX_REQUESTS_PER_MINUTE, Duration.ofMinutes(1));
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
        throws ServletException, IOException {
        if (rateLimiter.tryAcquire(request.getRemoteAddr())) {
            filterChain.doFilter(request, response);
            return;
        }
        response.setStatus(429);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ApiError body = ApiError.of(429, "RATE_LIMITED",
            "Too many login attempts. Please wait a minute and try again.", 60L);
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }
}
