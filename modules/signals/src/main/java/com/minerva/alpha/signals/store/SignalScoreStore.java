package com.minerva.alpha.signals.store;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.minerva.alpha.signals.scoring.Factor;
import com.minerva.alpha.signals.scoring.Part;
import com.minerva.alpha.signals.scoring.PartScore;
import com.minerva.alpha.signals.scoring.SignalScore;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class SignalScoreStore {

    private static final String COLUMNS = """
            ticker, as_of_date, model_version, total, technical, fundamental, momentum, sentiment, label,
            volatility_pct, factors, coverage, computed_at""";

    private final JdbcClient jdbc;
    private final JsonMapper json;

    SignalScoreStore(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Saves an available score, replacing that day's earlier one. */
    public void upsert(SignalScore s, Instant now) {
        jdbc.sql("INSERT INTO signal_scores (" + COLUMNS + """
                ) VALUES (:ticker, :date, :version, :total, :technical, :fundamental, :momentum, :sentiment, :label,
                          :volatility, :factors, :coverage, :now) AS n
                ON DUPLICATE KEY UPDATE model_version = n.model_version, total = n.total, technical = n.technical,
                    fundamental = n.fundamental, momentum = n.momentum, sentiment = n.sentiment, label = n.label,
                    volatility_pct = n.volatility_pct, factors = n.factors, coverage = n.coverage,
                    computed_at = n.computed_at
                """)
                .param("ticker", s.ticker())
                .param("date", s.asOfDate())
                .param("version", s.modelVersion())
                .param("total", s.total())
                .param("technical", s.parts().get(Part.TECHNICAL).score())
                .param("fundamental", s.parts().get(Part.FUNDAMENTAL).score())
                .param("momentum", s.parts().get(Part.MOMENTUM).score())
                .param("sentiment", s.parts().get(Part.SENTIMENT).score())
                .param("label", s.label())
                .param("volatility", s.volatilityPercent())
                .param("factors", json.writeValueAsString(s.factors()))
                .param("coverage", json.writeValueAsString(s.parts()))
                .param("now", LocalDateTime.ofInstant(now, ZoneOffset.UTC))
                .update();
    }

    public Optional<StoredScore> latest(String ticker) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM signal_scores WHERE ticker = :ticker ORDER BY as_of_date DESC LIMIT 1")
                .param("ticker", ticker)
                .query(this::row).optional();
    }

    public List<StoredScore> history(String ticker, LocalDate from) {
        return jdbc.sql("SELECT " + COLUMNS + """
                 FROM signal_scores WHERE ticker = :ticker AND as_of_date >= :from ORDER BY as_of_date
                """)
                .param("ticker", ticker)
                .param("from", from)
                .query(this::row).list();
    }

    /** Each ticker's latest score, by ticker. */
    public Map<String, StoredScore> latest(Collection<String> tickers) {
        if (tickers.isEmpty()) {
            return Map.of();
        }
        List<StoredScore> scores = jdbc.sql("SELECT " + COLUMNS + """
                 FROM (SELECT s.*, ROW_NUMBER() OVER (PARTITION BY ticker ORDER BY as_of_date DESC) AS rn
                         FROM signal_scores s WHERE ticker IN (:tickers)) ranked
                WHERE rn = 1
                """)
                .param("tickers", tickers)
                .query(this::row).list();
        Map<String, StoredScore> result = new HashMap<>();
        scores.forEach(s -> result.put(s.ticker(), s));
        return result;
    }

    /** Highest latest scores among tracked symbols scored on or after {@code since}. */
    public List<StoredScore> top(LocalDate since, int limit) {
        return jdbc.sql("SELECT " + COLUMNS + """
                 FROM (SELECT s.*, ROW_NUMBER() OVER (PARTITION BY s.ticker ORDER BY s.as_of_date DESC) AS rn
                         FROM signal_scores s JOIN symbols y ON y.ticker = s.ticker AND y.tracked AND y.active
                        WHERE s.as_of_date >= :since) ranked
                WHERE rn = 1 ORDER BY total DESC, ticker LIMIT :limit
                """)
                .param("since", since)
                .param("limit", limit)
                .query(this::row).list();
    }

    private StoredScore row(ResultSet rs, int rowNum) throws SQLException {
        Map<Part, PartScore> parts = new EnumMap<>(Part.class);
        parts.putAll(json.readValue(rs.getString("coverage"), new TypeReference<Map<Part, PartScore>>() {
        }));
        List<Factor> factors = json.readValue(rs.getString("factors"), new TypeReference<List<Factor>>() {
        });
        BigDecimal volatility = rs.getBigDecimal("volatility_pct");
        return new StoredScore(rs.getString("ticker"), rs.getObject("as_of_date", LocalDate.class),
                rs.getString("model_version"), rs.getBigDecimal("total").doubleValue(), rs.getString("label"), parts,
                factors, volatility == null ? null : volatility.doubleValue(),
                rs.getObject("computed_at", LocalDateTime.class).toInstant(ZoneOffset.UTC));
    }
}
