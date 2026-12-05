package com.minerva.alpha.signals.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.minerva.alpha.common.event.market.SignalScoreChanged;
import com.minerva.alpha.common.market.MarketDataReader;
import com.minerva.alpha.common.market.PriceBar;
import com.minerva.alpha.signals.SignalProperties;
import com.minerva.alpha.signals.scoring.ScoringInput;
import com.minerva.alpha.signals.scoring.ScoringModelV1;
import com.minerva.alpha.signals.scoring.SignalScore;
import com.minerva.alpha.signals.store.SignalScoreStore;
import com.minerva.alpha.signals.store.StoredScore;

/** Calculates, saves and reads opportunity scores. */
@Service
public class SignalService {

    private static final Logger log = LoggerFactory.getLogger(SignalService.class);
    /** Calendar days of history to load: enough for 252 trading days (52-week high) and the 200-day average. */
    static final int LOOKBACK_DAYS = 400;

    private final MarketDataReader market;
    private final SignalScoreStore store;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final SignalProperties properties;
    private final Clock clock;
    private final ScoringModelV1 model = new ScoringModelV1();

    SignalService(MarketDataReader market, SignalScoreStore store, ApplicationEventPublisher events,
            TransactionTemplate tx, SignalProperties properties, Clock clock) {
        this.market = market;
        this.store = store;
        this.events = events;
        this.tx = tx;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Scores {@code ticker} as of its latest stored bar and saves the result. Publishes {@link SignalScoreChanged}
     * when the label changes or the total moves by {@code changeThreshold} or more.
     *
     * @return the score, which is unavailable (and not saved) when there's too little price history
     */
    public SignalScore recalculate(String ticker) {
        Instant now = clock.instant();
        LocalDate today = LocalDate.now(clock.withZone(properties.marketZone()));
        LocalDate from = today.minusDays(LOOKBACK_DAYS);
        List<PriceBar> bars = market.bars(ticker, from, today);
        List<PriceBar> benchmark = ticker.equals(properties.benchmark()) ? List.of()
                : market.bars(properties.benchmark(), from, today);
        SignalScore score = model.score(new ScoringInput(ticker, bars, benchmark, market.fundamentals(ticker),
                market.headlines(ticker, now.minus(Duration.ofDays(properties.newsDays()))), now));
        if (!score.available()) {
            log.debug("No score for {}: {}", ticker, score.unavailableReason());
            return score;
        }
        tx.executeWithoutResult(status -> {
            Optional<StoredScore> previous = store.latest(ticker);
            store.upsert(score, now);
            if (changed(previous, score)) {
                events.publishEvent(new SignalScoreChanged(ticker, score.asOfDate(), decimal(score.total()),
                        previous.map(p -> decimal(p.total())).orElse(null), score.label(),
                        previous.map(StoredScore::label).orElse(null)));
            }
        });
        return score;
    }

    /** Recalculates each ticker, logging (not throwing) failures. */
    public void recalculateAll(Collection<String> tickers) {
        for (String ticker : tickers) {
            try {
                recalculate(ticker);
            } catch (RuntimeException e) {
                log.warn("Couldn't score {}: {}", ticker, e.getMessage());
            }
        }
    }

    public void recalculateTracked() {
        List<String> tickers = market.trackedTickers();
        recalculateAll(tickers);
        log.info("Recalculated scores for {} tracked symbols", tickers.size());
    }

    public Optional<StoredScore> latest(String ticker) {
        return store.latest(ticker);
    }

    public List<StoredScore> history(String ticker, int days) {
        return store.history(ticker, LocalDate.now(clock.withZone(properties.marketZone())).minusDays(days));
    }

    public Map<String, StoredScore> latest(Collection<String> tickers) {
        return store.latest(tickers);
    }

    /** The scanner: highest latest scores among tracked symbols scored in the last week. */
    public List<StoredScore> top(int limit) {
        return store.top(LocalDate.now(clock.withZone(properties.marketZone())).minusDays(7), limit);
    }

    private boolean changed(Optional<StoredScore> previous, SignalScore score) {
        return previous.isEmpty()
                || !previous.get().label().equals(score.label())
                || Math.abs(previous.get().total() - score.total()) >= properties.changeThreshold();
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }
}
