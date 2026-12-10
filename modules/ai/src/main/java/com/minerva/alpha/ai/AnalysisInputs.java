package com.minerva.alpha.ai;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.minerva.alpha.common.market.MarketDataReader;
import com.minerva.alpha.common.market.PriceBar;
import com.minerva.alpha.common.signal.ScoreLookup.ScoreBreakdown;

/** Gathers an analysis's data from stored market data. Never calls a provider. */
@Component
class AnalysisInputs {

    /** Finnhub metric name → the name the model sees, in the order shown. */
    private static final Map<String, String> FIGURES = figures();

    private final MarketDataReader market;
    private final AiProperties properties;
    private final Clock clock;

    AnalysisInputs(MarketDataReader market, AiProperties properties, Clock clock) {
        this.market = market;
        this.properties = properties;
        this.clock = clock;
    }

    AnalysisInput collect(ScoreBreakdown score) {
        String ticker = score.ticker();
        var company = market.company(ticker);
        Map<String, BigDecimal> stored = market.fundamentals(ticker);
        Map<String, BigDecimal> figures = new LinkedHashMap<>();
        FIGURES.forEach((key, name) -> {
            BigDecimal value = stored.get(key);
            if (value != null) {
                figures.put(name, value);
            }
        });
        // Bars up to the score's date, so the price lines describe the same day as the score
        List<PriceBar> bars = market.bars(ticker, score.asOfDate().minusYears(1).minusDays(7), score.asOfDate());
        PriceBar last = bars.isEmpty() ? null : bars.getLast();
        List<AnalysisInput.News> headlines = market
                .headlines(ticker, clock.instant().minus(Duration.ofDays(properties.newsDays())))
                .stream()
                .limit(properties.maxHeadlines())
                .map(h -> new AnalysisInput.News(h.publishedAt(), h.headline()))
                .toList();
        return new AnalysisInput(
                score,
                company.map(c -> c.name()).orElse(null),
                company.map(c -> c.industry()).orElse(null),
                figures,
                last == null ? null : last.close(),
                last == null ? null : last.date(),
                last == null ? null : change(bars, last, last.date().minusMonths(1)),
                last == null ? null : change(bars, last, last.date().minusYears(1)),
                headlines);
    }

    /** Percent change from the last close on or before {@code since}; null if the bars don't go back that far. */
    private static BigDecimal change(List<PriceBar> bars, PriceBar last, LocalDate since) {
        PriceBar base = null;
        for (PriceBar bar : bars) {
            if (bar.date().isAfter(since)) {
                break;
            }
            base = bar;
        }
        if (base == null || base.close().signum() == 0) {
            return null;
        }
        return last.close().subtract(base.close())
                .multiply(BigDecimal.valueOf(100))
                .divide(base.close(), 2, RoundingMode.HALF_UP);
    }

    private static Map<String, String> figures() {
        Map<String, String> figures = new LinkedHashMap<>();
        figures.put("peTTM", "P/E ratio (trailing 12 months)");
        figures.put("psTTM", "Price/sales (trailing 12 months)");
        figures.put("pb", "Price/book");
        figures.put("epsTTM", "Earnings per share (trailing 12 months)");
        figures.put("revenueGrowthTTMYoy", "Revenue growth, % year on year (trailing 12 months)");
        figures.put("grossMarginTTM", "Gross margin % (trailing 12 months)");
        figures.put("netProfitMarginTTM", "Net margin % (trailing 12 months)");
        figures.put("roeTTM", "Return on equity % (trailing 12 months)");
        figures.put("totalDebt/totalEquityQuarterly", "Debt to equity");
        figures.put("currentDividendYieldTTM", "Dividend yield %");
        figures.put("beta", "Beta (volatility against the market)");
        figures.put("52WeekHigh", "52-week high");
        figures.put("52WeekLow", "52-week low");
        return figures;
    }
}
