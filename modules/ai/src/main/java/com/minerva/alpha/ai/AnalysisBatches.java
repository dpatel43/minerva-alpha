package com.minerva.alpha.ai;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.stereotype.Service;

import com.anthropic.errors.AnthropicException;
import com.minerva.alpha.common.market.MarketDataReader;
import com.minerva.alpha.common.signal.ScoreLookup;
import com.minerva.alpha.common.signal.ScoreLookup.ScoreBreakdown;

/**
 * The nightly batch: after the evening scores, one Message Batch analyzes every tracked stock whose latest score has
 * no analysis yet (at half the price of single requests). A later run reads the results once Anthropic has finished.
 * Anything the batch misses is made on demand. Public for tests and the scheduler; does nothing while AI is off.
 */
@Service
@ConditionalOnBooleanProperty("minerva-alpha.ai.enabled")
public class AnalysisBatches {

    private static final Logger log = LoggerFactory.getLogger(AnalysisBatches.class);

    /** Scores older than this aren't analyzed at night (a stock that stopped trading); on demand still works. */
    private static final int MAX_SCORE_AGE_DAYS = 7;
    /** Anthropic finishes or expires a batch within 24 hours; give up on it after this. */
    private static final Duration GIVE_UP_AFTER = Duration.ofHours(30);
    private static final int PRUNE_LIMIT = 10_000;

    private final MarketDataReader market;
    private final ScoreLookup scores;
    private final AnalysisInputs inputs;
    private final AnalysisStore store;
    private final AnalysisModel model;
    private final AiProperties properties;
    private final AiMetrics metrics;
    private final Clock clock;

    AnalysisBatches(MarketDataReader market, ScoreLookup scores, AnalysisInputs inputs, AnalysisStore store,
            AnalysisModel model, AiProperties properties, AiMetrics metrics, Clock clock) {
        this.market = market;
        this.scores = scores;
        this.inputs = inputs;
        this.store = store;
        this.model = model;
        this.properties = properties;
        this.metrics = metrics;
        this.clock = clock;
    }

    /**
     * Sends one batch for tracked stocks without an analysis of their latest score (at most {@code batch-size}), and
     * prunes old daily views. Returns the batch id, or empty when there was nothing to send.
     */
    public Optional<String> submitNightly() {
        LocalDate today = LocalDate.now(clock.withZone(properties.marketZone()));
        store.pruneViews(today.minusDays(properties.viewRetention().toDays()), PRUNE_LIMIT);
        List<AnalysisInput> batch = new ArrayList<>();
        List<String> tracked = market.trackedTickers();
        for (int from = 0; from < tracked.size() && batch.size() < properties.batchSize(); from += 200) {
            List<String> chunk = tracked.subList(from, Math.min(from + 200, tracked.size()));
            Map<String, LocalDate> dates = scores.latestDates(chunk);
            dates.values().removeIf(d -> d.isBefore(today.minusDays(MAX_SCORE_AGE_DAYS)));
            Set<String> done = store.analyzed(dates);
            for (String ticker : chunk) {
                if (batch.size() >= properties.batchSize()) {
                    break;
                }
                if (dates.containsKey(ticker) && !done.contains(ticker)) {
                    scores.breakdown(ticker).ifPresent(score -> batch.add(inputs.collect(score)));
                }
            }
        }
        if (batch.isEmpty()) {
            log.info("AI analysis batch: nothing to analyze");
            return Optional.empty();
        }
        String id;
        try {
            id = model.submit(batch);
        } catch (AnthropicException e) {
            metrics.batch(AiMetrics.BatchResult.FAILED);
            log.warn("AI analysis batch not sent ({} stocks): {}", batch.size(), e.getMessage());
            return Optional.empty();
        }
        store.addBatch(id, batch.size(), clock.instant());
        metrics.batch(AiMetrics.BatchResult.SUBMITTED);
        log.info("AI analysis batch {} sent: {} stocks", id, batch.size());
        return Optional.of(id);
    }

    /** Saves the results of finished batches; returns how many analyses were saved. */
    public int collectFinished() {
        int saved = 0;
        for (AnalysisStore.Batch batch : store.submittedBatches(5)) {
            try {
                if (model.ended(batch.id())) {
                    saved += collect(batch.id());
                    store.finishBatch(batch.id(), AnalysisStore.BatchStatus.DONE, clock.instant());
                    metrics.batch(AiMetrics.BatchResult.DONE);
                } else if (batch.createdAt().plus(GIVE_UP_AFTER).isBefore(clock.instant())) {
                    store.finishBatch(batch.id(), AnalysisStore.BatchStatus.FAILED, clock.instant());
                    metrics.batch(AiMetrics.BatchResult.FAILED);
                    log.warn("AI analysis batch {} still not finished after {}; given up", batch.id(), GIVE_UP_AFTER);
                }
            } catch (AnthropicException e) {
                log.warn("AI analysis batch {} not checked: {}", batch.id(), e.getMessage());
            }
        }
        return saved;
    }

    private int collect(String batchId) {
        int[] saved = {0};
        Instant now = clock.instant();
        model.results(batchId, item -> {
            if (item.result() == null) {
                metrics.analysis(AiMetrics.Source.BATCH,
                        item.refused() ? AiMetrics.Outcome.REFUSED : AiMetrics.Outcome.FAILED);
                log.info("AI analysis of {} in batch {}: {}", item.ticker(), batchId, item.failure());
                return;
            }
            metrics.tokens(AiMetrics.Source.BATCH, item.result().inputTokens(), item.result().outputTokens());
            Optional<ScoreBreakdown> score = scores.breakdown(item.ticker());
            if (score.isEmpty() || !score.get().asOfDate().equals(item.asOfDate())) {
                // A newer score arrived meanwhile; this text explains an older one
                metrics.analysis(AiMetrics.Source.BATCH, AiMetrics.Outcome.STALE);
                return;
            }
            store.save(new AnalysisStore.Saved(item.ticker(), item.asOfDate(), score.get().total(),
                    score.get().label(), properties.model(), item.result().content(), AnalysisStore.Source.BATCH,
                    now), (int) item.result().inputTokens(), (int) item.result().outputTokens());
            metrics.analysis(AiMetrics.Source.BATCH, AiMetrics.Outcome.SAVED);
            saved[0]++;
        });
        log.info("AI analysis batch {} done: {} saved", batchId, saved[0]);
        return saved[0];
    }
}
