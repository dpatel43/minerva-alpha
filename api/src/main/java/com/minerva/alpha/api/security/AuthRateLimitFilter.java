package com.minerva.alpha.api.security;

import java.io.IOException;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.minerva.alpha.infrastructure.redis.RateLimiter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Per-client-IP rate limit on {@code /api/v1/auth/**}. Behind a load balancer, enable
 * {@code server.forward-headers-strategy} so {@link HttpServletRequest#getRemoteAddr()} is the real client.
 */
@Component
public class AuthRateLimitFilter extends OncePerRequestFilter {

    static final String PATH_PREFIX = "/api/v1/auth/";

    private final RateLimiter rateLimiter;
    private final Properties properties;

    AuthRateLimitFilter(RateLimiter rateLimiter, Properties properties) {
        this.rateLimiter = rateLimiter;
        this.properties = properties;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(PATH_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        RateLimiter.Decision decision = rateLimiter.tryAcquire(
                "auth:" + request.getRemoteAddr(), properties.limit(), properties.window());
        if (decision.allowed()) {
            chain.doFilter(request, response);
            return;
        }
        long retryAfterSeconds = Math.max(1, (decision.retryAfter().toMillis() + 999) / 1000);
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfterSeconds));
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write("""
                {"type":"about:blank","title":"Too Many Requests","status":429,\
                "detail":"Too many sign-in attempts. Try again later.","instance":"%s"}"""
                .formatted(request.getRequestURI().replace("\"", "")));
    }

    /**
     * @param limit  requests allowed per client IP per window
     * @param window window length
     */
    @ConfigurationProperties("minerva-alpha.rate-limit.auth")
    public record Properties(@DefaultValue("20") int limit, @DefaultValue("1m") Duration window) {
    }
}
