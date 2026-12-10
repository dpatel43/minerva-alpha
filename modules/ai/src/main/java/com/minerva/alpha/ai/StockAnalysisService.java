package com.minerva.alpha.ai;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import com.anthropic.errors.AnthropicException;
import com.minerva.alpha.common.error.NotFoundException;
import com.minerva.alpha.common.error.PlanLimitExceededException;
import com.minerva.alpha.common.error.UpstreamUnavailableException;
import com.minerva.alpha.common.plan.EntitlementLookup;
import com.minerva.alpha.common.signal.ScoreLookup;
import com.minerva.alpha.common.signal.ScoreLookup.ScoreBreakdown;

/**
 * Serves AI analyses to the app. One analysis per stock and score date, shared by every user: the nightly batch
 * usually made it already, otherwise it's made now (a few seconds). Each user may open as many different stocks a
 * day as the plan allows ({@code subscription_plans.max_daily_ai_analyses}; unlimited plans get a quiet cap); opening
 * the same stock again that day doesn't count. No database transaction spans the call to Anthropic.
 */
@Service
public class StockAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(StockAnalysisService.class);

    private final ScoreLookup scores;
    private final EntitlementLookup entitlements;
    private final AnalysisInputs inputs;
    private final AnalysisStore store;
    private final ObjectProvider<AnalysisModel> model;
    private final AiProperties properties;
    private final AiMetrics metrics;
    private final Clock clock;

    StockAnalysisService(ScoreLookup scores, EntitlementLookup entitlements, AnalysisInputs inputs,
            AnalysisStore store, ObjectProvider<AnalysisModel> model, AiProperties properties, AiMetrics metrics,
            Clock clock) {
        this.scores = scores;
        this.entitlements = entitlements;
        this.inputs = inputs;
        this.store = store;
        this.model = model;
        this.properties = properties;
        this.metrics = metrics;
        this.clock = clock;
    }

    /**
     * The analysis of {@code ticker}'s latest score for {@code userId}.
     *
     * @throws UpstreamUnavailableException AI analysis is off, or the model couldn't write one now (503)
     * @throws NotFoundException            the stock has no score yet (404)
     * @throws PlanLimitExceededException   the plan's daily allowance is used up (409)
     */
    public StockAnalysis analysisFor(UUID userId, String ticker) {
        AnalysisModel ai = model.getIfAvailable();
        if (!properties.enabled() || ai == null) {
            metrics.requested(AiMetrics.Request.UNAVAILABLE);
            throw new UpstreamUnavailableException("AI analysis isn't available yet");
        }
        Optional<ScoreBreakdown> found = scores.breakdown(ticker);
        if (found.isEmpty()) {
            metrics.requested(AiMetrics.Request.NO_SCORE);
            throw new NotFoundException("No score yet for " + ticker);
        }
        ScoreBreakdown score = found.get();
        LocalDate today = LocalDate.now(clock.withZone(properties.marketZone()));
        Integer limit = entitlements.maxDailyAiAnalyses(userId);
        int cap = limit != null ? limit : properties.unlimitedDailyCap();
        if (!store.viewed(userId, today, ticker) && store.views(userId, today) >= cap) {
            metrics.requested(AiMetrics.Request.LIMITED);
            throw new PlanLimitExceededException(limit != null
                    ? "Your plan includes " + limit + " AI analyses a day. Upgrade for unlimited analyses."
                    : "You've opened " + cap + " AI analyses today. Try again tomorrow.");
        }
        AnalysisStore.Saved analysis = store.find(ticker, score.asOfDate()).orElseGet(() -> analyzeNow(ai, score));
        store.addView(userId, today, ticker, clock.instant());
        metrics.requested(AiMetrics.Request.SERVED);
        AnalysisContent c = analysis.content();
        return new StockAnalysis(analysis.ticker(), analysis.asOfDate(), analysis.scoreTotal(), analysis.scoreLabel(),
                c.summary(), c.strengths(), c.risks(), c.newsTakeaways(), analysis.model(), analysis.createdAt(),
                store.views(userId, today), limit, StockAnalysis.DISCLAIMER);
    }

    private AnalysisStore.Saved analyzeNow(AnalysisModel ai, ScoreBreakdown score) {
        AnalysisModel.Result result;
        try {
            result = ai.analyze(inputs.collect(score));
        } catch (AnalysisModel.Unusable e) {
            metrics.analysis(AiMetrics.Source.LIVE,
                    e.refused ? AiMetrics.Outcome.REFUSED : AiMetrics.Outcome.FAILED);
            metrics.requested(AiMetrics.Request.UNAVAILABLE);
            log.warn("AI analysis for {} unusable: {}", score.ticker(), e.getMessage());
            throw new UpstreamUnavailableException("The AI analysis couldn't be written right now. Try again later.");
        } catch (AnthropicException e) {
            metrics.analysis(AiMetrics.Source.LIVE, AiMetrics.Outcome.FAILED);
            metrics.requested(AiMetrics.Request.UNAVAILABLE);
            log.warn("AI analysis for {} failed: {}", score.ticker(), e.getMessage());
            throw new UpstreamUnavailableException("The AI analysis couldn't be written right now. Try again later.",
                    e);
        }
        metrics.tokens(AiMetrics.Source.LIVE, result.inputTokens(), result.outputTokens());
        AnalysisStore.Saved saved = new AnalysisStore.Saved(score.ticker(), score.asOfDate(), score.total(),
                score.label(), properties.model(), result.content(), AnalysisStore.Source.LIVE, clock.instant());
        store.save(saved, (int) result.inputTokens(), (int) result.outputTokens());
        metrics.analysis(AiMetrics.Source.LIVE, AiMetrics.Outcome.SAVED);
        // Another request may have saved one first; that one is what everyone sees
        return store.find(score.ticker(), score.asOfDate()).orElse(saved);
    }
}
