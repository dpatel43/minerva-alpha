package com.minerva.alpha.ai;

import java.util.Locale;

import org.springframework.stereotype.Component;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * AI analysis numbers for Prometheus. Every series is bounded (no ticker or user tags).
 *
 * <ul>
 *   <li>{@code ai_analyses_total{source,result}}: analyses made, {@code source} live or batch, {@code result} saved,
 *       failed (API error, cut off or invalid), refused, or stale (a batch result for a score that has moved on)</li>
 *   <li>{@code ai_tokens_total{source,kind}}: input and output tokens billed, to estimate spend</li>
 *   <li>{@code ai_analysis_requests_total{result}}: app requests: served, limited (plan's daily allowance),
 *       no_score, unavailable (AI off or the model failed)</li>
 *   <li>{@code ai_batches_total{result}}: nightly batches submitted, done or failed</li>
 * </ul>
 */
@Component
class AiMetrics {

    enum Source { LIVE, BATCH }

    enum Outcome { SAVED, FAILED, REFUSED, STALE }

    enum Request { SERVED, LIMITED, NO_SCORE, UNAVAILABLE }

    enum BatchResult { SUBMITTED, DONE, FAILED }

    private final MeterRegistry registry;

    AiMetrics(MeterRegistry registry) {
        this.registry = registry;
        // Register the usual series at zero, so rates and alert rules work before the first event
        for (Source source : Source.values()) {
            for (Outcome outcome : Outcome.values()) {
                analyses(source, outcome);
            }
        }
        for (Request request : Request.values()) {
            request(request);
        }
    }

    void analysis(Source source, Outcome outcome) {
        analyses(source, outcome).increment();
    }

    void tokens(Source source, long input, long output) {
        tokenCounter(source, "input").increment(input);
        tokenCounter(source, "output").increment(output);
    }

    void requested(Request request) {
        request(request).increment();
    }

    void batch(BatchResult result) {
        Counter.builder("ai.batches").description("Nightly AI analysis batches")
                .tag("result", name(result)).register(registry).increment();
    }

    private Counter analyses(Source source, Outcome outcome) {
        return Counter.builder("ai.analyses").description("AI stock analyses made")
                .tag("source", name(source)).tag("result", name(outcome)).register(registry);
    }

    private Counter tokenCounter(Source source, String kind) {
        return Counter.builder("ai.tokens").description("Tokens billed for AI analyses")
                .tag("source", name(source)).tag("kind", kind).register(registry);
    }

    private Counter request(Request request) {
        return Counter.builder("ai.analysis.requests").description("App requests for an AI analysis")
                .tag("result", name(request)).register(registry);
    }

    private static String name(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }
}
