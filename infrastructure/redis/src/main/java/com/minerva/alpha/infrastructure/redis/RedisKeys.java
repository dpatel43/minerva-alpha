package com.minerva.alpha.infrastructure.redis;

/**
 * Every Redis key Minerva Alpha writes starts with {@code minerva-alpha:}, because the Redis server is shared with
 * other apps (like the {@code minerva-alpha.} prefix of our Kafka topics).
 */
public final class RedisKeys {

    public static final String PREFIX = "minerva-alpha:";

    private RedisKeys() {
    }

    /** {@code minerva-alpha:<parts joined by ':'>}, e.g. {@code key("quote", "AAPL")} = {@code minerva-alpha:quote:AAPL}. */
    public static String key(String... parts) {
        return PREFIX + String.join(":", parts);
    }
}
