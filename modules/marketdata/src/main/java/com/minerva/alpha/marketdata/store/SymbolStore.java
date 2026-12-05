package com.minerva.alpha.marketdata.store;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.minerva.alpha.marketdata.provider.SymbolInfo;

@Repository
public class SymbolStore {

    private static final String COLUMNS = "ticker, name, exchange, type, currency, active, tracked, history_loaded_through";

    private final JdbcClient jdbc;

    SymbolStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Inserts new symbols and refreshes existing ones; leaves {@code tracked} and history alone. */
    public void upsertAll(List<SymbolInfo> symbols, Instant now) {
        if (symbols.isEmpty()) {
            return;
        }
        JdbcClient.BatchSpec batch = jdbc.sql("""
                INSERT INTO symbols (ticker, name, exchange, type, currency, active, tracked, created_at, updated_at)
                VALUES (:ticker, :name, :exchange, :type, :currency, TRUE, FALSE, :now, :now) AS n
                ON DUPLICATE KEY UPDATE name = n.name, exchange = n.exchange, type = n.type, currency = n.currency,
                                        active = TRUE, updated_at = n.updated_at
                """).batch();
        for (SymbolInfo s : symbols) {
            batch.entry(e -> e.param("ticker", s.ticker())
                    .param("name", Db.truncate(s.name(), 255))
                    .param("exchange", Db.truncate(s.exchange(), 16))
                    .param("type", Db.truncate(s.type(), 16))
                    .param("currency", Db.truncate(s.currency(), 3))
                    .param("now", Db.utc(now)));
        }
        batch.update();
    }

    /** Marks symbols that the last full sync didn't return as inactive (delisted). */
    public int deactivateNotSeenSince(Instant syncStart) {
        return jdbc.sql("UPDATE symbols SET active = FALSE WHERE active AND updated_at < :since")
                .param("since", Db.utc(syncStart))
                .update();
    }

    public long count() {
        return jdbc.sql("SELECT COUNT(*) FROM symbols").query(Long.class).single();
    }

    public boolean existsActive(String ticker) {
        return jdbc.sql("SELECT COUNT(*) FROM symbols WHERE ticker = :ticker AND active")
                .param("ticker", ticker)
                .query(Long.class).single() > 0;
    }

    /** Returns true if the symbol exists and wasn't tracked before. */
    public boolean markTracked(String ticker, Instant now) {
        return jdbc.sql("UPDATE symbols SET tracked = TRUE, updated_at = :now WHERE ticker = :ticker AND NOT tracked")
                .param("ticker", ticker)
                .param("now", Db.utc(now))
                .update() == 1;
    }

    public List<String> trackedTickers() {
        return jdbc.sql("SELECT ticker FROM symbols WHERE tracked AND active ORDER BY ticker")
                .query(String.class).list();
    }

    public List<String> trackedWithoutHistory(int limit) {
        return jdbc.sql("""
                SELECT ticker FROM symbols
                WHERE tracked AND active AND history_loaded_through IS NULL
                ORDER BY updated_at, ticker LIMIT :limit
                """)
                .param("limit", limit)
                .query(String.class).list();
    }

    public void historyLoaded(String ticker, LocalDate through) {
        jdbc.sql("UPDATE symbols SET history_loaded_through = :through WHERE ticker = :ticker")
                .param("through", through)
                .param("ticker", ticker)
                .update();
    }

    public Optional<SymbolRow> find(String ticker) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM symbols WHERE ticker = :ticker")
                .param("ticker", ticker)
                .query(SymbolStore::row).optional();
    }

    public List<SymbolRow> findAll(Collection<String> tickers) {
        if (tickers.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT " + COLUMNS + " FROM symbols WHERE ticker IN (:tickers)")
                .param("tickers", tickers)
                .query(SymbolStore::row).list();
    }

    /** Active symbols whose ticker or name starts with {@code prefix}: exact ticker first, then tracked ones. */
    public List<SymbolRow> search(String prefix, int limit) {
        String like = prefix.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return jdbc.sql("SELECT " + COLUMNS + """
                 FROM symbols
                WHERE active AND (ticker LIKE :like OR name LIKE :like)
                ORDER BY ticker = :exact DESC, tracked DESC, ticker LIKE :like DESC, ticker
                LIMIT :limit
                """)
                .param("like", like)
                .param("exact", prefix)
                .param("limit", limit)
                .query(SymbolStore::row).list();
    }

    private static SymbolRow row(ResultSet rs, int rowNum) throws SQLException {
        return new SymbolRow(rs.getString("ticker"), rs.getString("name"), rs.getString("exchange"),
                rs.getString("type"), rs.getString("currency"), rs.getBoolean("active"), rs.getBoolean("tracked"),
                Db.date(rs, "history_loaded_through"));
    }
}
