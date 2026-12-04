package com.stockpilot.marketdata.query;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.stockpilot.common.error.NotFoundException;
import com.stockpilot.common.error.UpstreamUnavailableException;
import com.stockpilot.infrastructure.redis.RedisKeys;
import com.stockpilot.marketdata.MarketDataProperties;
import com.stockpilot.marketdata.provider.Quote;
import com.stockpilot.marketdata.provider.QuoteProvider;

import tools.jackson.databind.json.JsonMapper;

/** Current quotes, cached in Redis for {@code quoteCacheTtl} so repeated requests don't use up provider calls. */
@Service
public class QuoteService {

    private static final Logger log = LoggerFactory.getLogger(QuoteService.class);

    private final QuoteProvider provider;
    private final StockQueryService stocks;
    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final MarketDataProperties properties;

    QuoteService(QuoteProvider provider, StockQueryService stocks, StringRedisTemplate redis, JsonMapper json,
            MarketDataProperties properties) {
        this.provider = provider;
        this.stocks = stocks;
        this.redis = redis;
        this.json = json;
        this.properties = properties;
    }

    public Quote quote(String ticker) {
        stocks.requireExists(ticker);
        String key = RedisKeys.key("quote", ticker);
        Optional<Quote> cached = readCache(key);
        if (cached.isPresent()) {
            return cached.get();
        }
        if (!provider.isConfigured()) {
            throw new UpstreamUnavailableException("Quotes are not configured (no Finnhub API key)");
        }
        Quote quote = provider.quote(ticker).orElseThrow(() -> new NotFoundException("No quote for " + ticker));
        writeCache(key, quote);
        return quote;
    }

    private Optional<Quote> readCache(String key) {
        try {
            String value = redis.opsForValue().get(key);
            return value == null ? Optional.empty() : Optional.of(json.readValue(value, Quote.class));
        } catch (DataAccessException | tools.jackson.core.JacksonException e) {
            log.warn("Quote cache read failed for {}: {}", key, e.getMessage());
            return Optional.empty();
        }
    }

    private void writeCache(String key, Quote quote) {
        try {
            redis.opsForValue().set(key, json.writeValueAsString(quote), properties.quoteCacheTtl());
        } catch (DataAccessException e) {
            log.warn("Quote cache write failed for {}: {}", key, e.getMessage());
        }
    }
}
