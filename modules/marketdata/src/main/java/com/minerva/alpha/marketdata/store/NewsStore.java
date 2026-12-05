package com.minerva.alpha.marketdata.store;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.minerva.alpha.marketdata.provider.NewsArticle;

@Repository
public class NewsStore {

    private final JdbcClient jdbc;

    NewsStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Saves the articles of one ticker and provider that aren't stored yet, and returns the new rows' ids.
     */
    public List<Long> insertNew(String ticker, String provider, List<NewsArticle> articles, Instant insertTime) {
        if (articles.isEmpty()) {
            return List.of();
        }
        // DATETIME(6) keeps microseconds; truncate so the lookup below matches what was stored.
        Instant now = insertTime.truncatedTo(ChronoUnit.MICROS);
        Set<String> providerIds = articles.stream().map(NewsArticle::providerId).collect(Collectors.toSet());
        Set<String> existing = Set.copyOf(jdbc.sql("""
                SELECT provider_id FROM news_articles
                WHERE ticker = :ticker AND provider = :provider AND provider_id IN (:ids)
                """)
                .param("ticker", ticker)
                .param("provider", provider)
                .param("ids", providerIds)
                .query(String.class).list());
        List<NewsArticle> fresh = articles.stream()
                .filter(a -> !existing.contains(a.providerId()))
                .collect(Collectors.toMap(NewsArticle::providerId, a -> a, (a, b) -> a))
                .values().stream().toList();
        if (fresh.isEmpty()) {
            return List.of();
        }
        // IGNORE: another instance may have saved the same article in the meantime.
        JdbcClient.BatchSpec batch = jdbc.sql("""
                INSERT IGNORE INTO news_articles (ticker, provider, provider_id, headline, summary, url, source,
                                                  image_url, published_at, created_at)
                VALUES (:ticker, :provider, :providerId, :headline, :summary, :url, :source, :image, :published, :now)
                """).batch();
        for (NewsArticle a : fresh) {
            batch.entry(e -> e.param("ticker", ticker)
                    .param("provider", provider)
                    .param("providerId", a.providerId())
                    .param("headline", Db.truncate(a.headline(), 512))
                    .param("summary", a.summary())
                    .param("url", Db.truncate(a.url(), 1024))
                    .param("source", Db.truncate(a.source(), 128))
                    .param("image", Db.truncate(a.imageUrl(), 1024))
                    .param("published", Db.utc(a.publishedAt()))
                    .param("now", Db.utc(now)));
        }
        batch.update();
        return jdbc.sql("""
                SELECT id FROM news_articles
                WHERE ticker = :ticker AND provider = :provider AND provider_id IN (:ids) AND created_at = :now
                ORDER BY id
                """)
                .param("ticker", ticker)
                .param("provider", provider)
                .param("ids", fresh.stream().map(NewsArticle::providerId).toList())
                .param("now", Db.utc(now))
                .query(Long.class).list();
    }

    public List<StoredNews> recent(String ticker, int limit) {
        return jdbc.sql("""
                SELECT id, ticker, headline, summary, url, source, image_url, published_at
                FROM news_articles WHERE ticker = :ticker ORDER BY published_at DESC, id DESC LIMIT :limit
                """)
                .param("ticker", ticker)
                .param("limit", limit)
                .query(NewsStore::row).list();
    }

    public List<StoredNews> since(String ticker, Instant since) {
        return jdbc.sql("""
                SELECT id, ticker, headline, summary, url, source, image_url, published_at
                FROM news_articles WHERE ticker = :ticker AND published_at >= :since ORDER BY published_at DESC, id DESC
                """)
                .param("ticker", ticker)
                .param("since", Db.utc(since))
                .query(NewsStore::row).list();
    }

    private static StoredNews row(ResultSet rs, int rowNum) throws SQLException {
        return new StoredNews(rs.getLong("id"), rs.getString("ticker"), rs.getString("headline"),
                rs.getString("summary"), rs.getString("url"), rs.getString("source"), rs.getString("image_url"),
                Db.instant(rs, "published_at"));
    }
}
