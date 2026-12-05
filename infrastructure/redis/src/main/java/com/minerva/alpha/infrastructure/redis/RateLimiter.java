package com.minerva.alpha.infrastructure.redis;

import java.time.Duration;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Fixed-window rate limiter backed by Redis.
 *
 * <p>Fails open: if Redis is unavailable the request is allowed and a warning is logged, so a cache outage does
 * not lock every user out.
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    // INCR the counter and set its expiry on the first hit of the window, atomically.
    private static final RedisScript<Long> INCREMENT_SCRIPT = RedisScript.of("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then
              redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return count
            """, Long.class);

    private final StringRedisTemplate redis;

    public RateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * Records one hit for {@code key} and returns whether it is within {@code limit} hits per {@code window}.
     */
    public Decision tryAcquire(String key, int limit, Duration window) {
        String redisKey = RedisKeys.key("ratelimit", key);
        try {
            Long count = redis.execute(INCREMENT_SCRIPT, List.of(redisKey), Long.toString(window.toMillis()));
            if (count == null || count <= limit) {
                return Decision.ALLOWED;
            }
            Long ttlMillis = redis.getExpire(redisKey, java.util.concurrent.TimeUnit.MILLISECONDS);
            Duration retryAfter = ttlMillis == null || ttlMillis < 0 ? window : Duration.ofMillis(ttlMillis);
            return new Decision(false, retryAfter);
        } catch (DataAccessException e) {
            log.warn("Rate limiter unavailable, allowing request for key {}: {}", key, e.getMessage());
            return Decision.ALLOWED;
        }
    }

    public record Decision(boolean allowed, Duration retryAfter) {
        static final Decision ALLOWED = new Decision(true, Duration.ZERO);
    }
}
