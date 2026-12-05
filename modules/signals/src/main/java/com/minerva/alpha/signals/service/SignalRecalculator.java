package com.minerva.alpha.signals.service;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.minerva.alpha.common.event.market.DailyBarsIngested;
import com.minerva.alpha.common.event.market.FundamentalsUpdated;
import com.minerva.alpha.common.event.market.MarketTopics;
import com.minerva.alpha.common.event.market.NewsArticlesIngested;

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

    @KafkaListener(topics = MarketTopics.DAILY_BARS, groupId = "minerva-alpha-signals-bars")
    void onDailyBars(DailyBarsIngested event) {
        signals.recalculateAll(event.tickers());
    }

    @KafkaListener(topics = MarketTopics.FUNDAMENTALS, groupId = "minerva-alpha-signals-fundamentals")
    void onFundamentals(FundamentalsUpdated event) {
        signals.recalculateAll(java.util.List.of(event.ticker()));
    }

    @KafkaListener(topics = MarketTopics.NEWS, groupId = "minerva-alpha-signals-news")
    void onNews(NewsArticlesIngested event) {
        signals.recalculateAll(java.util.List.of(event.ticker()));
    }
}
