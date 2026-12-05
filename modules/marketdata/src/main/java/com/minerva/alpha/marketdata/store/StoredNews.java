package com.minerva.alpha.marketdata.store;

import java.time.Instant;

public record StoredNews(
        long id,
        String ticker,
        String headline,
        String summary,
        String url,
        String source,
        String imageUrl,
        Instant publishedAt) {
}
