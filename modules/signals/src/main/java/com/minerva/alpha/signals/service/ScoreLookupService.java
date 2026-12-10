package com.minerva.alpha.signals.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.minerva.alpha.common.signal.ScoreLookup;
import com.minerva.alpha.signals.store.StoredScore;

/** {@link ScoreLookup} for other modules (alerts, AI analysis). */
@Service
class ScoreLookupService implements ScoreLookup {

    private final SignalService signals;

    ScoreLookupService(SignalService signals) {
        this.signals = signals;
    }

    @Override
    public Map<String, LatestScore> latest(Collection<String> tickers) {
        Map<String, LatestScore> result = new LinkedHashMap<>();
        signals.latest(tickers).forEach((ticker, score) -> result.put(ticker,
                new LatestScore(total(score), score.label())));
        return result;
    }

    @Override
    public Optional<ScoreBreakdown> breakdown(String ticker) {
        return signals.latest(ticker).map(s -> new ScoreBreakdown(
                s.ticker(),
                s.asOfDate(),
                s.modelVersion(),
                total(s),
                s.label(),
                s.parts().entrySet().stream()
                        .map(e -> new PartLine(e.getKey().name(), e.getValue().score(), e.getValue().maxPoints()))
                        .toList(),
                s.factors().stream()
                        .map(f -> new FactorLine(f.part().name(), f.name(), f.points(), f.maxPoints(),
                                f.direction().name(), f.reason()))
                        .toList()));
    }

    @Override
    public Map<String, LocalDate> latestDates(Collection<String> tickers) {
        Map<String, LocalDate> result = new LinkedHashMap<>();
        signals.latest(tickers).forEach((ticker, score) -> result.put(ticker, score.asOfDate()));
        return result;
    }

    private static BigDecimal total(StoredScore score) {
        return BigDecimal.valueOf(score.total()).setScale(2, RoundingMode.HALF_UP);
    }
}
