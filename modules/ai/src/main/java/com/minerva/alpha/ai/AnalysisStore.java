package com.minerva.alpha.ai;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

/**
 * The AI tables: saved analyses (one per stock and score date), nightly batches, and per-user daily views. Every
 * query is by primary key or an index and bounded. DATETIME columns hold UTC.
 */
@Component
class AnalysisStore {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    AnalysisStore(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    record Saved(String ticker, LocalDate asOfDate, BigDecimal scoreTotal, String scoreLabel, String model,
            AnalysisContent content, Source source, Instant createdAt) {
    }

    enum Source { BATCH, LIVE }

    enum BatchStatus { SUBMITTED, DONE, FAILED }

    record Batch(String id, int requests, Instant createdAt) {
    }

    Optional<Saved> find(String ticker, LocalDate asOfDate) {
        return jdbc.sql("""
                SELECT ticker, as_of_date, score_total, score_label, model, content, source, created_at
                  FROM stock_analyses WHERE ticker = :ticker AND as_of_date = :date
                """)
                .param("ticker", ticker)
                .param("date", asOfDate)
                .query(this::saved).optional();
    }

    /** Of the given tickers, those that already have an analysis for the given score date. */
    Set<String> analyzed(Map<String, LocalDate> scoreDates) {
        Set<String> result = new HashSet<>();
        List<Map.Entry<String, LocalDate>> entries = new ArrayList<>(scoreDates.entrySet());
        for (int from = 0; from < entries.size(); from += 200) {
            List<Map.Entry<String, LocalDate>> chunk = entries.subList(from, Math.min(from + 200, entries.size()));
            StringBuilder sql = new StringBuilder("SELECT ticker FROM stock_analyses WHERE (ticker, as_of_date) IN (");
            List<Object> params = new ArrayList<>();
            for (int i = 0; i < chunk.size(); i++) {
                sql.append(i == 0 ? "" : ", ").append("(?, ?)");
                params.add(chunk.get(i).getKey());
                params.add(chunk.get(i).getValue());
            }
            sql.append(')');
            result.addAll(jdbc.sql(sql.toString()).params(params).query(String.class).list());
        }
        return result;
    }

    /** Saves an analysis unless one exists for that stock and date (two at once: the first stays). */
    void save(Saved a, int inputTokens, int outputTokens) {
        jdbc.sql("""
                INSERT INTO stock_analyses (ticker, as_of_date, score_total, score_label, model, content, source,
                                            input_tokens, output_tokens, created_at)
                VALUES (:ticker, :date, :total, :label, :model, :content, :source, :input, :output, :created)
                ON DUPLICATE KEY UPDATE ticker = ticker
                """)
                .param("ticker", a.ticker())
                .param("date", a.asOfDate())
                .param("total", a.scoreTotal())
                .param("label", a.scoreLabel())
                .param("model", a.model())
                .param("content", json.writeValueAsString(a.content()))
                .param("source", a.source().name())
                .param("input", inputTokens)
                .param("output", outputTokens)
                .param("created", utc(a.createdAt()))
                .update();
    }

    void addBatch(String id, int requests, Instant now) {
        jdbc.sql("INSERT INTO ai_analysis_batches (id, requests, status, created_at) VALUES (:id, :n, 'SUBMITTED', :now)")
                .param("id", id)
                .param("n", requests)
                .param("now", utc(now))
                .update();
    }

    List<Batch> submittedBatches(int limit) {
        return jdbc.sql("""
                SELECT id, requests, created_at FROM ai_analysis_batches
                 WHERE status = 'SUBMITTED' ORDER BY created_at LIMIT :limit
                """)
                .param("limit", limit)
                .query((rs, n) -> new Batch(rs.getString("id"), rs.getInt("requests"), instant(rs, "created_at")))
                .list();
    }

    void finishBatch(String id, BatchStatus status, Instant now) {
        jdbc.sql("UPDATE ai_analysis_batches SET status = :status, finished_at = :now WHERE id = :id")
                .param("status", status.name())
                .param("now", utc(now))
                .param("id", id)
                .update();
    }

    boolean viewed(UUID userId, LocalDate date, String ticker) {
        return jdbc.sql("""
                SELECT COUNT(*) FROM ai_analysis_views WHERE user_id = :user AND view_date = :date AND ticker = :ticker
                """)
                .param("user", bytes(userId))
                .param("date", date)
                .param("ticker", ticker)
                .query(Integer.class).single() > 0;
    }

    int views(UUID userId, LocalDate date) {
        return jdbc.sql("SELECT COUNT(*) FROM ai_analysis_views WHERE user_id = :user AND view_date = :date")
                .param("user", bytes(userId))
                .param("date", date)
                .query(Integer.class).single();
    }

    void addView(UUID userId, LocalDate date, String ticker, Instant now) {
        jdbc.sql("""
                INSERT IGNORE INTO ai_analysis_views (user_id, view_date, ticker, created_at)
                VALUES (:user, :date, :ticker, :now)
                """)
                .param("user", bytes(userId))
                .param("date", date)
                .param("ticker", ticker)
                .param("now", utc(now))
                .update();
    }

    /** Deletes up to {@code limit} views from before {@code before}; returns how many. */
    int pruneViews(LocalDate before, int limit) {
        return jdbc.sql("DELETE FROM ai_analysis_views WHERE view_date < :before LIMIT :limit")
                .param("before", before)
                .param("limit", limit)
                .update();
    }

    private Saved saved(ResultSet rs, int row) throws SQLException {
        return new Saved(
                rs.getString("ticker"),
                rs.getObject("as_of_date", LocalDate.class),
                rs.getBigDecimal("score_total"),
                rs.getString("score_label"),
                rs.getString("model"),
                json.readValue(rs.getString("content"), AnalysisContent.class),
                Source.valueOf(rs.getString("source")),
                instant(rs, "created_at"));
    }

    /** Same layout as Hibernate's UUID → BINARY(16) in the other modules. */
    static byte[] bytes(UUID id) {
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits())
                .array();
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        LocalDateTime value = rs.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }
}
