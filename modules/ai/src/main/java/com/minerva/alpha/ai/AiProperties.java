package com.minerva.alpha.ai;

import java.time.Duration;
import java.time.ZoneId;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * AI stock analysis: an explanation of a stock's score by Claude ({@code minerva-alpha.ai.*}).
 *
 * @param enabled           off: the analysis endpoint answers 503 and nothing calls Anthropic
 * @param apiKey            Anthropic API key (its own workspace with a spend limit); required when enabled
 * @param baseUrl           Anthropic's API (a fake server in tests)
 * @param model             the model for every analysis
 * @param maxTokens         output cap per analysis, thinking included
 * @param timeout           per request to Anthropic, for on-demand analyses a user waits for
 * @param newsDays          how far back headlines go into an analysis
 * @param maxHeadlines      most headlines per analysis (newest first)
 * @param unlimitedDailyCap analyses a day for plans without a limit (a quiet guard against scripts)
 * @param batchSize         most stocks per nightly batch; the rest are made on demand
 * @param viewRetention     how long per-user daily views are kept (only today's count)
 * @param marketZone        the zone whose date the daily allowance follows
 */
@ConfigurationProperties("minerva-alpha.ai")
public record AiProperties(
        boolean enabled,
        String apiKey,
        @DefaultValue("https://api.anthropic.com") String baseUrl,
        @DefaultValue("claude-haiku-5-5") String model,
        @DefaultValue("4000") long maxTokens,
        @DefaultValue("60s") Duration timeout,
        @DefaultValue("3") int newsDays,
        @DefaultValue("15") int maxHeadlines,
        @DefaultValue("100") int unlimitedDailyCap,
        @DefaultValue("500") int batchSize,
        @DefaultValue("30d") Duration viewRetention,
        @DefaultValue("America/New_York") ZoneId marketZone) {

    public AiProperties {
        if (enabled && (apiKey == null || apiKey.isBlank())) {
            throw new IllegalArgumentException(
                    "minerva-alpha.ai.api-key (ANTHROPIC_API_KEY) is required when minerva-alpha.ai.enabled is true");
        }
        if (maxTokens < 1000 || newsDays < 1 || maxHeadlines < 0 || unlimitedDailyCap < 1 || batchSize < 1) {
            throw new IllegalArgumentException("minerva-alpha.ai: max-tokens must be at least 1000, news-days, "
                    + "unlimited-daily-cap and batch-size at least 1, max-headlines not negative");
        }
    }
}
