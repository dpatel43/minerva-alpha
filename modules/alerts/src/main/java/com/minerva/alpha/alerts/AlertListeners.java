package com.minerva.alpha.alerts;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.minerva.alpha.common.event.market.DailyBarsIngested;
import com.minerva.alpha.common.event.market.MarketTopics;
import com.minerva.alpha.common.event.market.SignalScoreChanged;

/** Checks alerts when new daily bars are saved and when scores move. {@link AlertEvaluator} never throws. */
@Component
class AlertListeners {

    private final AlertEvaluator evaluator;

    AlertListeners(AlertEvaluator evaluator) {
        this.evaluator = evaluator;
    }

    @KafkaListener(topics = MarketTopics.DAILY_BARS, groupId = "minerva-alpha-alerts-bars")
    void onDailyBars(DailyBarsIngested event) {
        evaluator.checkDailyBars(event.tickers());
    }

    @KafkaListener(topics = MarketTopics.SIGNAL_SCORES, groupId = "minerva-alpha-alerts-scores")
    void onScoreChanged(SignalScoreChanged event) {
        evaluator.onScoreChanged(event);
    }
}
