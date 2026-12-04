package com.stockpilot.signals.service;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.stockpilot.common.event.market.DailyBarsIngested;
import com.stockpilot.common.event.market.FundamentalsUpdated;
import com.stockpilot.common.event.market.MarketTopics;
import com.stockpilot.common.event.market.NewsArticlesIngested;

/**
 * Recalculates scores when market data changes. {@link SignalService#recalculateAll} logs failures instead of
 * throwing, so records aren't redelivered.
 */
@Component
class SignalRecalculator {

    private final SignalService signals;

    SignalRecalculator(SignalService signals) {
        this.signals = signals;
    }

    @KafkaListener(topics = MarketTopics.DAILY_BARS, groupId = "stockpilot-signals-bars")
    void onDailyBars(DailyBarsIngested event) {
        signals.recalculateAll(event.tickers());
    }

    @KafkaListener(topics = MarketTopics.FUNDAMENTALS, groupId = "stockpilot-signals-fundamentals")
    void onFundamentals(FundamentalsUpdated event) {
        signals.recalculateAll(java.util.List.of(event.ticker()));
    }

    @KafkaListener(topics = MarketTopics.NEWS, groupId = "stockpilot-signals-news")
    void onNews(NewsArticlesIngested event) {
        signals.recalculateAll(java.util.List.of(event.ticker()));
    }
}
