package com.minerva.alpha.marketdata.provider;

import java.time.Instant;

/** A news article about {@code ticker}. {@code providerId} is the provider's own article id. */
public record NewsArticle(
        String provider,
        String providerId,
        String ticker,
        String headline,
        String summary,
        String url,
        String source,
        String imageUrl,
        Instant publishedAt) {
}
