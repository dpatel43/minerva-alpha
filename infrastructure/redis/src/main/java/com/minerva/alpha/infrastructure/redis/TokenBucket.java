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
 * Token-bucket rate limiter in Redis, shared by every app instance. A bucket holds up to {@code burst} tokens and
 * refills smoothly at {@code perMinute}; each call takes one. Unlike a fixed window, it never allows more than
 * {@code burst} calls at once or more than {@code burst + perMinute} in any minute.
 *
 * <p>The script reads the time from Redis, so instances with skewed clocks share one view. Fails open: if Redis is
 * unavailable the call is allowed and a warning is logged.
 */
@Component
public class TokenBucket {

    private static final Logger log = LoggerFactory.getLogger(TokenBucket.class);

    // Returns 0 when a token was taken, else the milliseconds until one is available (nothing is taken).
    private static final RedisScript<Long> TAKE_SCRIPT = RedisScript.of("""
            local time = redis.call('TIME')
            local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
            local rate = tonumber(ARGV[1]) / 60000
            local burst = tonumber(ARGV[2])
            local state = redis.call('HMGET', KEYS[1], 'tokens', 'at')
            local tokens = tonumber(state[1]) or burst
            local at = tonumber(state[2]) or now
            tokens = math.min(burst, tokens + math.max(0, now - at) * rate)
            local wait = 0
            if tokens >= 1 then
              tokens = tokens - 1
            else
              wait = math.ceil((1 - tokens) / rate)
            end
            redis.call('HSET', KEYS[1], 'tokens', tostring(tokens), 'at', tostring(now))
            redis.call('PEXPIRE', KEYS[1], math.ceil(burst / rate) + 60000)
            return wait
            """, Long.class);

    private final StringRedisTemplate redis;

    public TokenBucket(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * Takes a token from bucket {@code key} if one is available.
     *
     * @return zero if the call may go ahead, otherwise how long until a token is available
     */
    public Duration tryTake(String key, int perMinute, int burst) {
        if (perMinute < 1 || burst < 1) {
            throw new IllegalArgumentException("perMinute and burst must be at least 1");
        }
        String redisKey = RedisKeys.key("bucket", key);
        try {
            Long waitMillis = redis.execute(TAKE_SCRIPT, List.of(redisKey), Integer.toString(perMinute),
                    Integer.toString(burst));
            return waitMillis == null || waitMillis <= 0 ? Duration.ZERO : Duration.ofMillis(waitMillis);
        } catch (DataAccessException e) {
            log.warn("Token bucket unavailable, allowing call for {}: {}", key, e.getMessage());
            return Duration.ZERO;
        }
    }
}
