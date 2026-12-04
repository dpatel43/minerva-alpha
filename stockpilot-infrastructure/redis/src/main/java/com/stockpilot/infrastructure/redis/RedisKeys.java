package com.stockpilot.infrastructure.redis;

/**
 * Every Redis key StockPilot writes starts with {@code stockpilot:}, because the Redis server is shared with
 * other apps (like the {@code stockpilot.} prefix of our Kafka topics).
 */
public final class RedisKeys {

    public static final String PREFIX = "stockpilot:";

    private RedisKeys() {
    }

    /** {@code stockpilot:<parts joined by ':'>}, e.g. {@code key("quote", "AAPL")} = {@code stockpilot:quote:AAPL}. */
    public static String key(String... parts) {
        return PREFIX + String.join(":", parts);
    }
}
