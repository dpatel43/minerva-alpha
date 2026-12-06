package com.minerva.alpha.signals.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.minerva.alpha.common.signal.ScoreLookup;

/** {@link ScoreLookup} for other modules (alerts). */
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
                new LatestScore(BigDecimal.valueOf(score.total()).setScale(2, RoundingMode.HALF_UP), score.label())));
        return result;
    }
}
