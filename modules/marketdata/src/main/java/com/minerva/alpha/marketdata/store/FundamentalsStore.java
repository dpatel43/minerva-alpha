package com.minerva.alpha.marketdata.store;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.minerva.alpha.marketdata.provider.CompanyProfile;
import com.minerva.alpha.marketdata.provider.KeyMetrics;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class FundamentalsStore {

    private final JdbcClient jdbc;
    private final JsonMapper json;

    FundamentalsStore(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public void upsertProfile(CompanyProfile p, Instant now) {
        jdbc.sql("""
                INSERT INTO company_profiles (ticker, name, country, industry, exchange, currency, market_cap_millions,
                                              shares_outstanding_millions, ipo_date, logo_url, web_url, updated_at)
                VALUES (:ticker, :name, :country, :industry, :exchange, :currency, :marketCap, :shares, :ipo, :logo,
                        :web, :now) AS n
                ON DUPLICATE KEY UPDATE name = n.name, country = n.country, industry = n.industry,
                    exchange = n.exchange, currency = n.currency, market_cap_millions = n.market_cap_millions,
                    shares_outstanding_millions = n.shares_outstanding_millions, ipo_date = n.ipo_date,
                    logo_url = n.logo_url, web_url = n.web_url, updated_at = n.updated_at
                """)
                .param("ticker", p.ticker())
                .param("name", Db.truncate(p.name(), 255))
                .param("country", Db.truncate(p.country(), 64))
                .param("industry", Db.truncate(p.industry(), 128))
                .param("exchange", Db.truncate(p.exchange(), 128))
                .param("currency", Db.truncate(p.currency(), 8))
                .param("marketCap", p.marketCapMillions())
                .param("shares", p.sharesOutstandingMillions())
                .param("ipo", p.ipoDate())
                .param("logo", Db.truncate(p.logoUrl(), 512))
                .param("web", Db.truncate(p.webUrl(), 512))
                .param("now", Db.utc(now))
                .update();
    }

    public void upsertMetrics(KeyMetrics m, Instant now) {
        jdbc.sql("""
                INSERT INTO key_metrics (ticker, pe_ttm, ps_ttm, pb, eps_ttm, revenue_growth_ttm_yoy, gross_margin_ttm,
                                         net_margin_ttm, roe_ttm, debt_to_equity, dividend_yield, beta, high_52w,
                                         low_52w, raw_json, updated_at)
                VALUES (:ticker, :pe, :ps, :pb, :eps, :growth, :gross, :net, :roe, :de, :div, :beta, :high, :low,
                        :raw, :now) AS n
                ON DUPLICATE KEY UPDATE pe_ttm = n.pe_ttm, ps_ttm = n.ps_ttm, pb = n.pb, eps_ttm = n.eps_ttm,
                    revenue_growth_ttm_yoy = n.revenue_growth_ttm_yoy, gross_margin_ttm = n.gross_margin_ttm,
                    net_margin_ttm = n.net_margin_ttm, roe_ttm = n.roe_ttm, debt_to_equity = n.debt_to_equity,
                    dividend_yield = n.dividend_yield, beta = n.beta, high_52w = n.high_52w, low_52w = n.low_52w,
                    raw_json = n.raw_json, updated_at = n.updated_at
                """)
                .param("ticker", m.ticker())
                .param("pe", m.peTtm())
                .param("ps", m.psTtm())
                .param("pb", m.pb())
                .param("eps", m.epsTtm())
                .param("growth", m.revenueGrowthTtmYoy())
                .param("gross", m.grossMarginTtm())
                .param("net", m.netMarginTtm())
                .param("roe", m.roeTtm())
                .param("de", m.debtToEquity())
                .param("div", m.dividendYield())
                .param("beta", m.beta())
                .param("high", m.high52w())
                .param("low", m.low52w())
                .param("raw", m.raw() == null ? null : json.writeValueAsString(m.raw()))
                .param("now", Db.utc(now))
                .update();
    }

    public Optional<CompanyProfile> profile(String ticker) {
        return jdbc.sql("SELECT * FROM company_profiles WHERE ticker = :ticker")
                .param("ticker", ticker)
                .query(FundamentalsStore::profileRow).optional();
    }

    /** Key metrics without the raw provider data. */
    public Optional<KeyMetrics> metrics(String ticker) {
        return jdbc.sql("SELECT * FROM key_metrics WHERE ticker = :ticker")
                .param("ticker", ticker)
                .query(FundamentalsStore::metricsRow).optional();
    }

    /** Every numeric metric from the provider's raw data, by the provider's name. */
    public Map<String, BigDecimal> rawMetrics(String ticker) {
        Optional<String> raw = jdbc.sql("SELECT raw_json FROM key_metrics WHERE ticker = :ticker")
                .param("ticker", ticker)
                .query((rs, n) -> rs.getString("raw_json")).optional();
        Map<String, BigDecimal> result = new HashMap<>();
        raw.filter(json -> !json.isBlank()).ifPresent(json -> {
            Map<String, Object> values = this.json.readValue(json, new TypeReference<Map<String, Object>>() {
            });
            values.forEach((key, value) -> {
                if (value instanceof Number number) {
                    result.put(key, new BigDecimal(number.toString()));
                }
            });
        });
        return result;
    }

    private static CompanyProfile profileRow(ResultSet rs, int rowNum) throws SQLException {
        return new CompanyProfile(rs.getString("ticker"), rs.getString("name"), rs.getString("country"),
                rs.getString("industry"), rs.getString("exchange"), rs.getString("currency"),
                rs.getBigDecimal("market_cap_millions"), rs.getBigDecimal("shares_outstanding_millions"),
                Db.date(rs, "ipo_date"), rs.getString("logo_url"), rs.getString("web_url"));
    }

    private static KeyMetrics metricsRow(ResultSet rs, int rowNum) throws SQLException {
        return new KeyMetrics(rs.getString("ticker"), rs.getBigDecimal("pe_ttm"), rs.getBigDecimal("ps_ttm"),
                rs.getBigDecimal("pb"), rs.getBigDecimal("eps_ttm"), rs.getBigDecimal("revenue_growth_ttm_yoy"),
                rs.getBigDecimal("gross_margin_ttm"), rs.getBigDecimal("net_margin_ttm"), rs.getBigDecimal("roe_ttm"),
                rs.getBigDecimal("debt_to_equity"), rs.getBigDecimal("dividend_yield"), rs.getBigDecimal("beta"),
                rs.getBigDecimal("high_52w"), rs.getBigDecimal("low_52w"), null);
    }
}
