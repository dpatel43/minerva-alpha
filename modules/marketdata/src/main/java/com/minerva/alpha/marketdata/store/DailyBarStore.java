package com.minerva.alpha.marketdata.store;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.minerva.alpha.marketdata.provider.DailyBar;

@Repository
public class DailyBarStore {

    private static final String COLUMNS = "ticker, trade_date, open, high, low, close, volume, vwap";

    private final JdbcClient jdbc;

    DailyBarStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Inserts or replaces bars; running it again with the same bars changes nothing. */
    public void upsert(List<DailyBar> bars, String source) {
        if (bars.isEmpty()) {
            return;
        }
        JdbcClient.BatchSpec batch = jdbc.sql("""
                INSERT INTO daily_bars (ticker, trade_date, open, high, low, close, volume, vwap, source)
                VALUES (:ticker, :date, :open, :high, :low, :close, :volume, :vwap, :source) AS n
                ON DUPLICATE KEY UPDATE open = n.open, high = n.high, low = n.low, close = n.close,
                                        volume = n.volume, vwap = n.vwap, source = n.source
                """).batch();
        for (DailyBar b : bars) {
            batch.entry(e -> e.param("ticker", b.ticker())
                    .param("date", b.tradeDate())
                    .param("open", b.open())
                    .param("high", b.high())
                    .param("low", b.low())
                    .param("close", b.close())
                    .param("volume", b.volume())
                    .param("vwap", b.vwap())
                    .param("source", source));
        }
        batch.update();
    }

    /** The most recent trading day stored for any tracked symbol. */
    public Optional<LocalDate> latestTradeDate() {
        // MAX() over no rows is NULL, which JdbcClient's single() rejects; map the column directly.
        return jdbc.sql("""
                SELECT MAX(b.trade_date) AS latest FROM daily_bars b JOIN symbols s ON s.ticker = b.ticker WHERE s.tracked
                """).query((rs, n) -> Optional.ofNullable(Db.date(rs, "latest"))).single();
    }

    public List<DailyBar> bars(String ticker, LocalDate from, LocalDate to) {
        return jdbc.sql("SELECT " + COLUMNS + """
                 FROM daily_bars WHERE ticker = :ticker AND trade_date BETWEEN :from AND :to ORDER BY trade_date
                """)
                .param("ticker", ticker)
                .param("from", from)
                .param("to", to)
                .query(DailyBarStore::row).list();
    }

    /** The latest two bars of each ticker (newest first), for "last close and day change". */
    public Map<String, List<DailyBar>> latestTwo(Collection<String> tickers) {
        if (tickers.isEmpty()) {
            return Map.of();
        }
        List<DailyBar> bars = jdbc.sql("SELECT " + COLUMNS + """
                 FROM (SELECT b.*, ROW_NUMBER() OVER (PARTITION BY ticker ORDER BY trade_date DESC) AS rn
                         FROM daily_bars b WHERE ticker IN (:tickers)) ranked
                WHERE rn <= 2 ORDER BY ticker, trade_date DESC
                """)
                .param("tickers", tickers)
                .query(DailyBarStore::row).list();
        return bars.stream().collect(Collectors.groupingBy(DailyBar::ticker, LinkedHashMap::new, Collectors.toList()));
    }

    private static DailyBar row(ResultSet rs, int rowNum) throws SQLException {
        return new DailyBar(rs.getString("ticker"), Db.date(rs, "trade_date"), rs.getBigDecimal("open"),
                rs.getBigDecimal("high"), rs.getBigDecimal("low"), rs.getBigDecimal("close"), rs.getLong("volume"),
                rs.getBigDecimal("vwap"));
    }
}
