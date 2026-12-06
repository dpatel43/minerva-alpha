package com.minerva.alpha.marketdata;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.minerva.alpha.common.market.LivePrices;
import com.minerva.alpha.marketdata.provider.Quote;
import com.minerva.alpha.marketdata.query.QuoteService;

/** {@link LivePrices} from the quote provider (Finnhub), through the shared quote cache. */
@Service
class LivePricesService implements LivePrices {

    private static final Logger log = LoggerFactory.getLogger(LivePricesService.class);

    /** Background callers queue behind other jobs for the call limit, but not for minutes. */
    private static final Duration MAX_WAIT = Duration.ofSeconds(30);

    private final QuoteService quotes;

    LivePricesService(QuoteService quotes) {
        this.quotes = quotes;
    }

    @Override
    public boolean isAvailable() {
        return quotes.isConfigured();
    }

    @Override
    public Optional<BigDecimal> currentPrice(String ticker) {
        try {
            return quotes.quoteForJob(ticker, MAX_WAIT).map(Quote::price);
        } catch (RuntimeException e) {
            log.warn("No live price for {}: {}", ticker, e.getMessage());
            return Optional.empty();
        }
    }
}
