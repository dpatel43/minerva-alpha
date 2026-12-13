package com.minerva.alpha.alerts;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import com.minerva.alpha.common.event.market.SignalScoreChanged;
import com.minerva.alpha.common.market.LivePrices;
import com.minerva.alpha.common.market.MarketDataReader;
import com.minerva.alpha.common.market.PriceBar;
import com.minerva.alpha.common.plan.PlanTier;
import com.minerva.alpha.common.plan.UserPlanLookup;
import com.minerva.alpha.common.signal.ScoreLookup;

/**
 * Checks active alerts against new data and fires the ones whose condition holds. Every entry point logs failures
 * instead of throwing, so Kafka records aren't redelivered and one bad symbol doesn't stop the rest.
 */
@Service
public class AlertEvaluator {

    private static final Logger log = LoggerFactory.getLogger(AlertEvaluator.class);

    private static final Set<AlertKind> PRICE = EnumSet.of(AlertKind.PRICE_ABOVE, AlertKind.PRICE_BELOW);
    private static final Set<AlertKind> PERCENT = EnumSet.of(AlertKind.PERCENT_UP, AlertKind.PERCENT_DOWN);
    /** Kinds checked against prices (both the level and the day's move). */
    private static final Set<AlertKind> PRICE_OR_PERCENT = EnumSet.of(AlertKind.PRICE_ABOVE, AlertKind.PRICE_BELOW,
            AlertKind.PERCENT_UP, AlertKind.PERCENT_DOWN);
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final int PREVIOUS_CLOSE_LOOKBACK_DAYS = 10;
    private static final Set<AlertKind> SCORE_THRESHOLD = EnumSet.of(AlertKind.SCORE_ABOVE, AlertKind.SCORE_BELOW);
    private static final Set<AlertKind> SCORE_ALL = EnumSet.of(AlertKind.SCORE_ABOVE, AlertKind.SCORE_BELOW,
            AlertKind.SCORE_RISES_BY, AlertKind.SCORE_FALLS_BY, AlertKind.LABEL_CHANGE);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MMM d", Locale.US);
    private static final String DISCLAIMER = " Informational only, not investment advice.";

    private final AlertRepository alerts;
    private final AlertTrigger trigger;
    private final LivePrices livePrices;
    private final MarketDataReader market;
    private final ScoreLookup scores;
    private final UserPlanLookup plans;
    private final AlertProperties properties;
    private final AlertMetrics metrics;
    private final Clock clock;

    AlertEvaluator(AlertRepository alerts, AlertTrigger trigger, LivePrices livePrices, MarketDataReader market,
            ScoreLookup scores, UserPlanLookup plans, AlertProperties properties, AlertMetrics metrics, Clock clock) {
        this.metrics = metrics;
        this.alerts = alerts;
        this.trigger = trigger;
        this.livePrices = livePrices;
        this.market = market;
        this.scores = scores;
        this.plans = plans;
        this.properties = properties;
        this.clock = clock;
    }

    /** Checks price alerts against live quotes (scheduled during market hours). @return alerts fired */
    public int checkLivePrices() {
        if (!livePrices.isAvailable()) {
            log.debug("No quote provider configured; skipping live price alerts");
            return 0;
        }
        List<String> tickers = activeTickers(PRICE_OR_PERCENT, properties.liveMaxSymbols() + 1);
        if (tickers.size() > properties.liveMaxSymbols()) {
            log.warn("More than {} symbols have price alerts; the rest are checked at the daily close only",
                    properties.liveMaxSymbols());
            tickers = tickers.subList(0, properties.liveMaxSymbols());
        }
        metrics.liveSymbols(tickers.size());
        int fired = 0;
        for (String ticker : tickers) {
            try {
                Optional<BigDecimal> price = livePrices.currentPrice(ticker);
                if (price.isPresent()) {
                    fired += checkLivePrice(ticker, price.get());
                    fired += checkLivePercent(ticker, price.get());
                }
            } catch (RuntimeException e) {
                log.warn("Live price alert check failed for {}: {}", ticker, e.getMessage());
            }
        }
        metrics.fired(AlertMetrics.Source.LIVE, fired);
        return fired;
    }

    /**
     * Checks price alerts against each symbol's latest daily bar: its high for "above", its low for "below", so a
     * level crossed during the day counts even if the live check missed it. Bars from before an alert was armed are
     * ignored. @return alerts fired
     */
    public int checkDailyBars(List<String> tickers) {
        if (tickers.isEmpty()) {
            return 0;
        }
        int fired = 0;
        for (String ticker : activeTickersAmong(PRICE_OR_PERCENT, tickers)) {
            try {
                List<PriceBar> bars = recentBars(ticker);
                if (!bars.isEmpty()) {
                    fired += checkBar(ticker, bars.getLast());
                }
                fired += checkBarPercent(ticker, bars);
            } catch (RuntimeException e) {
                log.warn("Daily price alert check failed for {}: {}", ticker, e.getMessage());
            }
        }
        metrics.fired(AlertMetrics.Source.DAILY_CLOSE, fired);
        return fired;
    }

    /** Checks score and label alerts when a symbol's score moved. @return alerts fired */
    public int onScoreChanged(SignalScoreChanged event) {
        try {
            int fired = 0;
            Map<UUID, Boolean> allowed = new HashMap<>();
            for (Alert alert : activeAlerts(event.ticker(), SCORE_ALL)) {
                if (!scoreAlertsAllowed(alert.getUserId(), allowed)) {
                    continue;
                }
                if (alert.getKind() == AlertKind.LABEL_CHANGE) {
                    fired += fireLabelChange(alert, event) ? 1 : 0;
                } else if (alert.getKind().isScoreMove()) {
                    fired += fireScoreMove(alert, event) ? 1 : 0;
                } else if (event.total() != null) {
                    fired += fireScoreThreshold(alert, event.total(), event.label()) ? 1 : 0;
                }
            }
            metrics.fired(AlertMetrics.Source.SCORE, fired);
            return fired;
        } catch (RuntimeException e) {
            log.warn("Score alert check failed for {}: {}", event.ticker(), e.getMessage());
            return 0;
        }
    }

    /**
     * Safety net for score thresholds, after the evening rescore: a score that drifts across a threshold in small
     * steps doesn't produce a {@link SignalScoreChanged} event. @return alerts fired
     */
    public int checkScores() {
        try {
            List<String> tickers = activeTickers(SCORE_THRESHOLD, Integer.MAX_VALUE);
            Map<String, ScoreLookup.LatestScore> latest = scores.latest(tickers);
            Map<UUID, Boolean> allowed = new HashMap<>();
            int fired = 0;
            for (var entry : latest.entrySet()) {
                for (Alert alert : activeAlerts(entry.getKey(), SCORE_THRESHOLD)) {
                    if (scoreAlertsAllowed(alert.getUserId(), allowed)) {
                        fired += fireScoreThreshold(alert, entry.getValue().total(), entry.getValue().label()) ? 1 : 0;
                    }
                }
            }
            metrics.fired(AlertMetrics.Source.SCORE, fired);
            return fired;
        } catch (RuntimeException e) {
            log.warn("Score alert check failed: {}", e.getMessage());
            return 0;
        }
    }

    private int checkLivePrice(String ticker, BigDecimal price) {
        int fired = 0;
        for (Alert alert : activeAlerts(ticker, PRICE)) {
            BigDecimal threshold = alert.getThreshold();
            boolean above = alert.getKind() == AlertKind.PRICE_ABOVE;
            if (above ? price.compareTo(threshold) >= 0 : price.compareTo(threshold) <= 0) {
                String title = "%s %s %s".formatted(ticker, above ? "rose to" : "fell to", Decimals.money(price));
                String body = "%s is trading at %s, %s your alert at %s.%s".formatted(ticker, Decimals.money(price),
                        above ? "at or above" : "at or below", Decimals.money(threshold), DISCLAIMER);
                fired += trigger.fire(alert, null, title, body) ? 1 : 0;
            }
        }
        return fired;
    }

    private int checkBar(String ticker, PriceBar bar) {
        int fired = 0;
        for (Alert alert : activeAlerts(ticker, PRICE)) {
            LocalDate armedDay = LocalDate.ofInstant(alert.getArmedAt(), properties.marketZone());
            if (bar.date().isBefore(armedDay)) {
                continue;
            }
            BigDecimal threshold = alert.getThreshold();
            boolean above = alert.getKind() == AlertKind.PRICE_ABOVE;
            BigDecimal extreme = above ? bar.high() : bar.low();
            if (extreme == null || (above ? extreme.compareTo(threshold) < 0 : extreme.compareTo(threshold) > 0)) {
                continue;
            }
            String title = "%s %s %s".formatted(ticker, above ? "reached" : "fell to", Decimals.money(threshold));
            String body = "%s's %s on %s was %s (close %s), %s your alert at %s.%s".formatted(ticker,
                    above ? "high" : "low", DAY.format(bar.date()), Decimals.money(extreme),
                    Decimals.money(bar.close()), above ? "at or above" : "at or below", Decimals.money(threshold),
                    DISCLAIMER);
            fired += trigger.fire(alert, null, title, body) ? 1 : 0;
        }
        return fired;
    }

    private boolean fireScoreThreshold(Alert alert, BigDecimal total, String label) {
        BigDecimal threshold = alert.getThreshold();
        boolean above = alert.getKind() == AlertKind.SCORE_ABOVE;
        if (above ? total.compareTo(threshold) < 0 : total.compareTo(threshold) > 0) {
            return false;
        }
        String ticker = alert.getTicker();
        String title = "%s score %s %s".formatted(ticker, above ? "rose to" : "fell to", Decimals.score(total));
        String body = "%s's opportunity score is %s (%s), %s your alert at %s.%s".formatted(ticker,
                Decimals.score(total), Labels.describe(label), above ? "at or above" : "at or below",
                Decimals.score(threshold), DISCLAIMER);
        return trigger.fire(alert, null, title, body);
    }

    /** Fires a score-move alert when the score moved from the previous one by its threshold or more, in its direction. */
    private boolean fireScoreMove(Alert alert, SignalScoreChanged event) {
        if (event.total() == null || event.previousTotal() == null || event.asOfDate() == null) {
            return false;
        }
        BigDecimal change = event.total().subtract(event.previousTotal());
        boolean up = alert.getKind() == AlertKind.SCORE_RISES_BY;
        BigDecimal move = up ? change : change.negate();
        if (move.compareTo(alert.getThreshold()) < 0) {
            return false;
        }
        String ticker = alert.getTicker();
        String title = "%s score %s %s points".formatted(ticker, up ? "rose" : "fell",
                Decimals.percent(move));
        String body = "%s's opportunity score moved from %s to %s (%s), %s %s points. Your alert is at %s points.%s"
                .formatted(ticker, Decimals.score(event.previousTotal()), Decimals.score(event.total()),
                        Labels.describe(event.label()), up ? "up" : "down", Decimals.percent(move),
                        Decimals.percent(alert.getThreshold()), DISCLAIMER);
        return trigger.fire(alert, event.asOfDate().toString(), title, body);
    }

    private boolean fireLabelChange(Alert alert, SignalScoreChanged event) {
        if (event.previousLabel() == null || event.label() == null || event.label().equals(event.previousLabel())) {
            return false;
        }
        String ticker = alert.getTicker();
        String title = "%s is now %s".formatted(ticker, Labels.describe(event.label()));
        String body = "%s's setup changed from %s to %s (score %s).%s".formatted(ticker,
                Labels.describe(event.previousLabel()), Labels.describe(event.label()),
                event.total() == null ? "n/a" : Decimals.score(event.total()), DISCLAIMER);
        return trigger.fire(alert, event.asOfDate() + ":" + event.label(), title, body);
    }

    /** Users who downgraded keep their score alerts, but they don't fire. */
    private boolean scoreAlertsAllowed(UUID userId, Map<UUID, Boolean> cache) {
        return cache.computeIfAbsent(userId, id -> plans.currentPlan(id).includes(PlanTier.PRO));
    }

    /** The last few days of daily bars, oldest first: the latest is the day being checked, the one before it the reference. */
    private List<PriceBar> recentBars(String ticker) {
        LocalDate today = today();
        return market.bars(ticker, today.minusDays(PREVIOUS_CLOSE_LOOKBACK_DAYS), today);
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(properties.marketZone()));
    }

    /**
     * Checks percent alerts against a live price, measured from the last close before today. The live check runs
     * in market hours, so today's bar isn't there yet. @return alerts fired
     */
    private int checkLivePercent(String ticker, BigDecimal price) {
        List<Alert> percentAlerts = activeAlerts(ticker, PERCENT);
        if (percentAlerts.isEmpty()) {
            return 0;
        }
        LocalDate today = today();
        List<PriceBar> earlier = recentBars(ticker).stream().filter(b -> b.date().isBefore(today)).toList();
        if (earlier.isEmpty()) {
            return 0;
        }
        BigDecimal previousClose = earlier.getLast().close();
        BigDecimal change = changePercent(previousClose, price);
        int fired = 0;
        for (Alert alert : percentAlerts) {
            fired += firePercent(alert, change, previousClose, price, today.toString()) ? 1 : 0;
        }
        return fired;
    }

    /**
     * Checks percent alerts against the day's close, measured from the close before it. Bars from before an alert
     * was armed are ignored. @return alerts fired
     */
    private int checkBarPercent(String ticker, List<PriceBar> bars) {
        if (bars.size() < 2) {
            return 0;
        }
        PriceBar day = bars.getLast();
        BigDecimal previousClose = bars.get(bars.size() - 2).close();
        BigDecimal change = changePercent(previousClose, day.close());
        int fired = 0;
        for (Alert alert : activeAlerts(ticker, PERCENT)) {
            LocalDate armedDay = LocalDate.ofInstant(alert.getArmedAt(), properties.marketZone());
            if (day.date().isBefore(armedDay)) {
                continue;
            }
            fired += firePercent(alert, change, previousClose, day.close(), day.date().toString()) ? 1 : 0;
        }
        return fired;
    }

    /**
     * The move from {@code previousClose} to {@code price}, in percent, to 4 decimal places; null if there is no
     * usable reference price.
     */
    static BigDecimal changePercent(BigDecimal previousClose, BigDecimal price) {
        if (previousClose == null || price == null || previousClose.signum() <= 0) {
            return null;
        }
        return price.subtract(previousClose).multiply(HUNDRED).divide(previousClose, 4, RoundingMode.HALF_UP);
    }

    /** Fires a percent alert once for {@code dayKey} when the move is far enough in its direction. */
    private boolean firePercent(Alert alert, BigDecimal change, BigDecimal previousClose, BigDecimal price,
            String dayKey) {
        if (change == null) {
            return false;
        }
        BigDecimal threshold = alert.getThreshold();
        boolean up = alert.getKind() == AlertKind.PERCENT_UP;
        boolean reached = up ? change.compareTo(threshold) >= 0 : change.negate().compareTo(threshold) >= 0;
        if (!reached) {
            return false;
        }
        String ticker = alert.getTicker();
        String direction = up ? "up" : "down";
        String move = Decimals.percent(change.abs()) + "%";
        String title = "%s %s %s today".formatted(ticker, direction, move);
        String body = "%s is %s %s today, from %s to %s. Your alert is at %s%%.%s".formatted(ticker, direction, move,
                Decimals.money(previousClose), Decimals.money(price), Decimals.percent(threshold), DISCLAIMER);
        return trigger.fire(alert, dayKey, title, body);
    }

    private List<String> activeTickers(Set<AlertKind> kinds, int max) {
        return alerts.activeTickers(kinds, Limit.of(max));
    }

    private List<String> activeTickersAmong(Set<AlertKind> kinds, List<String> tickers) {
        return alerts.activeTickersAmong(kinds, tickers);
    }

    private List<Alert> activeAlerts(String ticker, Set<AlertKind> kinds) {
        return alerts.findByTickerAndActiveTrueAndKindIn(ticker, kinds);
    }
}
