package com.minerva.alpha.signals.scoring;

import static com.minerva.alpha.signals.indicators.Indicators.last;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.minerva.alpha.common.market.Headline;
import com.minerva.alpha.common.market.PriceBar;
import com.minerva.alpha.signals.indicators.Indicators;
import com.minerva.alpha.signals.sentiment.KeywordSentimentScorer;

/**
 * Opportunity score, model v1: fixed rules, no AI. Technical 40, fundamental 30, momentum 15, news sentiment 15.
 *
 * <p>A factor without data is skipped and its part is scaled up from the factors that had data. A part needs at
 * least half of its factors; the total is scaled from the parts that were scored. Thresholds are deliberately simple
 * and live here, so a change means a new model version.
 */
public final class ScoringModelV1 {

    public static final String VERSION = "v1";
    public static final int MIN_BARS = 60;
    static final int TREND_BARS = 200;

    private final KeywordSentimentScorer sentiment = new KeywordSentimentScorer();

    public SignalScore score(ScoringInput input) {
        List<PriceBar> bars = input.bars();
        LocalDate asOf = bars.isEmpty() ? null : bars.getLast().date();
        if (bars.size() < MIN_BARS) {
            return new SignalScore(input.ticker(), asOf, VERSION, null, null, Map.of(), List.of(), null,
                    "Not enough price history (%d of %d days)".formatted(bars.size(), MIN_BARS));
        }
        Series s = Series.of(bars);
        List<Factor> factors = new ArrayList<>();
        Map<Part, PartScore> parts = new EnumMap<>(Part.class);

        parts.put(Part.TECHNICAL, part(Part.TECHNICAL, technical(s), 8, factors));
        parts.put(Part.MOMENTUM, part(Part.MOMENTUM, momentum(s, input), 3, factors));
        parts.put(Part.FUNDAMENTAL, input.fundamentals() == null
                ? new PartScore(null, Part.FUNDAMENTAL.maxPoints(), 0, 8)
                : part(Part.FUNDAMENTAL, fundamental(input.fundamentals()), 8, factors));
        parts.put(Part.SENTIMENT, input.headlines() == null
                ? new PartScore(null, Part.SENTIMENT.maxPoints(), 0, 1)
                : part(Part.SENTIMENT, List.of(sentiment(input)), 1, factors));

        double points = 0;
        double max = 0;
        for (PartScore p : parts.values()) {
            if (p.score() != null) {
                points += p.score();
                max += p.maxPoints();
            }
        }
        double total = round(points / max * 100);
        double atr = last(Indicators.atr(s.high, s.low, s.close, 14));
        Double volatility = Double.isNaN(atr) ? null : round(atr / s.lastClose() * 100);
        return new SignalScore(input.ticker(), asOf, VERSION, total, SignalScore.labelFor(total), parts,
                List.copyOf(factors), volatility, null);
    }

    /** Scales a part from its available factors; null score if fewer than half of them had data. */
    private static PartScore part(Part part, List<Factor> available, int total, List<Factor> sink) {
        sink.addAll(available);
        if (available.isEmpty() || available.size() * 2 < total) {
            return new PartScore(null, part.maxPoints(), available.size(), total);
        }
        double points = available.stream().mapToDouble(Factor::points).sum();
        double max = available.stream().mapToDouble(Factor::maxPoints).sum();
        return new PartScore(round(points / max * part.maxPoints()), part.maxPoints(), available.size(), total);
    }

    // ---- Technical (40)

    private static List<Factor> technical(Series s) {
        List<Factor> f = new ArrayList<>();
        double price = s.lastClose();

        if (s.size() >= TREND_BARS) {
            double sma50 = last(Indicators.sma(s.close, 50));
            double sma200 = last(Indicators.sma(s.close, 200));
            double points = (price > sma200 ? 4 : 0) + (price > sma50 ? 4 : 0) + (sma50 > sma200 ? 4 : 0);
            String reason = price > sma200 && sma50 > sma200 ? "Above the 200-day average in an uptrend"
                    : price < sma200 && sma50 < sma200 ? "Below the 200-day average in a downtrend"
                    : "Mixed position against the 50- and 200-day averages";
            f.add(factor(Part.TECHNICAL, "TREND", "Trend (SMA 50/200)", pct(price / sma200 - 1), points, 12, reason));
        }

        double rsi = last(Indicators.rsi(s.close, 14));
        if (!Double.isNaN(rsi)) {
            f.add(factor(Part.TECHNICAL, "RSI", "RSI (14)", round(rsi), rsiPoints(rsi), 6, rsiReason(rsi)));
        }

        Indicators.Macd macd = Indicators.macd(s.close, 12, 26, 9);
        double line = last(macd.line());
        double signal = last(macd.signal());
        double histogram = last(macd.histogram());
        double previousHistogram = macd.histogram().length > 1 ? macd.histogram()[macd.histogram().length - 2] : Double.NaN;
        if (!Double.isNaN(signal) && !Double.isNaN(previousHistogram)) {
            boolean above = line > signal;
            boolean rising = histogram > previousHistogram;
            f.add(factor(Part.TECHNICAL, "MACD", "MACD (12/26/9)", round(histogram), (above ? 5 : 0) + (rising ? 3 : 0),
                    8, (above ? "MACD above its signal line" : "MACD below its signal line")
                            + (rising ? ", momentum improving" : ", momentum fading")));
        }

        double ema9 = last(Indicators.ema(s.close, 9));
        double ema21 = last(Indicators.ema(s.close, 21));
        if (!Double.isNaN(ema21)) {
            boolean up = ema9 > ema21;
            f.add(factor(Part.TECHNICAL, "EMA", "EMA 9/21", pct(ema9 / ema21 - 1), up ? 4 : 0, 4,
                    up ? "Short-term average above the 21-day" : "Short-term average below the 21-day"));
        }

        Indicators.Bands bands = Indicators.bollinger(s.close, 20, 2);
        double width = last(bands.upper()) - last(bands.lower());
        if (!Double.isNaN(width) && width > 0) {
            double position = (price - last(bands.lower())) / width;
            double points = position > 1 ? 1 : position >= 0.5 && position <= 0.9 ? 3 : position >= 0.2 ? 2 : 1;
            String reason = position > 1 ? "Above the upper Bollinger Band: stretched"
                    : position < 0 ? "Below the lower Bollinger Band: under pressure"
                    : position >= 0.5 ? "In the upper half of its Bollinger range" : "In the lower half of its Bollinger range";
            f.add(factor(Part.TECHNICAL, "BOLLINGER", "Bollinger Bands (20, 2)", round(position), points, 3, reason));
        }

        double relativeVolume = Indicators.relativeVolume(s.volume, 20);
        if (!Double.isNaN(relativeVolume)) {
            boolean upDay = price >= s.close[s.size() - 2];
            double points = relativeVolume >= 1.5 ? (upDay ? 3 : 0) : 1.5;
            String reason = relativeVolume >= 1.5 ? (upDay ? "Heavy volume on a rising day" : "Heavy volume on a falling day")
                    : "Normal volume";
            f.add(factor(Part.TECHNICAL, "REL_VOLUME", "Relative volume (20 days)", round(relativeVolume), points, 3,
                    reason));
        }

        double vwap = Indicators.rollingVwap(s.typical, s.volume, 20);
        if (!Double.isNaN(vwap)) {
            boolean above = price > vwap;
            f.add(factor(Part.TECHNICAL, "VWAP", "Price vs 20-day VWAP", pct(price / vwap - 1), above ? 2 : 0, 2,
                    above ? "Above the 20-day volume-weighted price" : "Below the 20-day volume-weighted price"));
        }

        Indicators.Range range = Indicators.range(s.high, s.low, 60);
        double span = range.resistance() - range.support();
        if (span > 0) {
            double position = (price - range.support()) / span;
            double points = position >= 0.98 ? 2 : position >= 0.5 ? 1.5 : position > 0.1 ? 1 : 0.5;
            String reason = position >= 0.98 ? "At its 60-day high (breakout)"
                    : position <= 0.1 ? "Near 60-day support" : "Inside its 60-day range";
            f.add(factor(Part.TECHNICAL, "SUPPORT_RESISTANCE", "60-day support/resistance", round(position), points, 2,
                    reason));
        }
        return f;
    }

    static double rsiPoints(double rsi) {
        if (rsi >= 70) {
            return 2;
        }
        if (rsi >= 55) {
            return 6;
        }
        if (rsi >= 45) {
            return 3;
        }
        if (rsi >= 30) {
            return 2;
        }
        return 3;
    }

    private static String rsiReason(double rsi) {
        return rsi >= 70 ? "Overbought" : rsi >= 55 ? "Bullish momentum" : rsi >= 45 ? "Neutral"
                : rsi >= 30 ? "Weak momentum" : "Oversold: possible rebound";
    }

    // ---- Momentum (15)

    private static List<Factor> momentum(Series s, ScoringInput input) {
        List<Factor> f = new ArrayList<>();

        double[][] horizons = {{21, 1.5}, {63, 1.5}, {126, 2}};
        double points = 0;
        double max = 0;
        for (double[] h : horizons) {
            double r = Indicators.returnOver(s.close, (int) h[0]);
            if (!Double.isNaN(r)) {
                points += r > 0 ? h[1] : 0;
                max += h[1];
            }
        }
        if (max > 0) {
            double scaled = points / max * 5;
            f.add(factor(Part.MOMENTUM, "RETURNS", "1/3/6-month returns", pct(Indicators.returnOver(s.close, 21)),
                    round(scaled), 5, scaled >= 3.3 ? "Mostly positive recent returns"
                            : scaled <= 1.7 ? "Mostly negative recent returns" : "Mixed recent returns"));
        }

        double stock3m = Indicators.returnOver(s.close, 63);
        Double bench3m = benchmarkReturn(input.benchmark(), s.dates[s.size() - 1], s.dates[Math.max(0, s.size() - 64)]);
        if (!Double.isNaN(stock3m) && bench3m != null && !input.ticker().equals("SPY")) {
            double diff = stock3m - bench3m;
            double rsPoints = diff > 0.05 ? 6 : diff > 0 ? 4 : diff > -0.05 ? 2 : 0;
            f.add(factor(Part.MOMENTUM, "RELATIVE_STRENGTH", "3-month return vs S&P 500 (SPY)", pct(diff), rsPoints, 6,
                    diff > 0 ? "Outperforming the market" : "Underperforming the market"));
        }

        int from = Math.max(0, s.size() - 252);
        double high = java.util.Arrays.stream(s.high, from, s.size()).max().orElse(Double.NaN);
        if (high > 0) {
            double ratio = s.lastClose() / high;
            double hPoints = ratio >= 0.95 ? 4 : ratio >= 0.85 ? 3 : ratio >= 0.7 ? 1.5 : 0;
            f.add(factor(Part.MOMENTUM, "NEAR_HIGH", "Distance from 52-week high", pct(ratio - 1), hPoints, 4,
                    ratio >= 0.95 ? "Near its 52-week high" : ratio < 0.7 ? "Far below its 52-week high"
                            : "Below its 52-week high"));
        }
        return f;
    }

    /** SPY's return between the two dates, using its closes on (or just before) them. */
    private static Double benchmarkReturn(List<PriceBar> benchmark, LocalDate to, LocalDate from) {
        if (benchmark == null || benchmark.isEmpty()) {
            return null;
        }
        Double end = closeOnOrBefore(benchmark, to);
        Double start = closeOnOrBefore(benchmark, from);
        return end == null || start == null || start == 0 || from.equals(to) ? null : end / start - 1;
    }

    private static Double closeOnOrBefore(List<PriceBar> bars, LocalDate date) {
        Double close = null;
        for (PriceBar bar : bars) {
            if (bar.date().isAfter(date)) {
                break;
            }
            close = bar.close().doubleValue();
        }
        return close;
    }

    // ---- Fundamental (30); values are Finnhub's (percentages as percent, ratios as plain numbers)

    private static List<Factor> fundamental(Map<String, BigDecimal> m) {
        List<Factor> f = new ArrayList<>();
        Double revenueGrowth = metric(m, "revenueGrowthTTMYoy");
        if (revenueGrowth != null) {
            double p = revenueGrowth >= 20 ? 5 : revenueGrowth >= 10 ? 4 : revenueGrowth >= 5 ? 3 : revenueGrowth >= 0 ? 2 : 0;
            f.add(factor(Part.FUNDAMENTAL, "REVENUE_GROWTH", "Revenue growth (TTM, YoY %)", round(revenueGrowth), p, 5,
                    revenueGrowth >= 10 ? "Strong revenue growth" : revenueGrowth >= 0 ? "Modest revenue growth"
                            : "Revenue shrinking"));
        }
        Double epsGrowth = metric(m, "epsGrowthTTMYoy");
        if (epsGrowth != null) {
            double p = epsGrowth >= 20 ? 5 : epsGrowth >= 10 ? 4 : epsGrowth >= 0 ? 2.5 : 0;
            f.add(factor(Part.FUNDAMENTAL, "EPS_GROWTH", "EPS growth (TTM, YoY %)", round(epsGrowth), p, 5,
                    epsGrowth >= 10 ? "Strong earnings growth" : epsGrowth >= 0 ? "Modest earnings growth"
                            : "Earnings shrinking"));
        }
        Double pe = metric(m, "peTTM", "peBasicExclExtraTTM");
        if (pe != null) {
            double p = pe <= 0 ? 0 : pe < 15 ? 4 : pe < 25 ? 3 : pe < 40 ? 2 : 1;
            f.add(factor(Part.FUNDAMENTAL, "PE", "P/E (TTM)", round(pe), p, 4,
                    pe <= 0 ? "Not profitable" : pe < 25 ? "Reasonable valuation" : "Expensive on earnings"));
        }
        Double ps = metric(m, "psTTM");
        if (ps != null && ps > 0) {
            double p = ps < 2 ? 3 : ps < 5 ? 2.5 : ps < 10 ? 1.5 : 0.5;
            f.add(factor(Part.FUNDAMENTAL, "PS", "Price/sales (TTM)", round(ps), p, 3,
                    ps < 5 ? "Reasonable price for its sales" : "Expensive on sales"));
        }
        Double debtToEquity = metric(m, "totalDebt/totalEquityQuarterly", "totalDebt/totalEquityAnnual");
        if (debtToEquity != null) {
            double p = debtToEquity < 0 ? 0 : debtToEquity < 0.5 ? 4 : debtToEquity < 1 ? 3 : debtToEquity < 2 ? 2 : 0.5;
            f.add(factor(Part.FUNDAMENTAL, "DEBT_TO_EQUITY", "Debt/equity", round(debtToEquity), p, 4,
                    debtToEquity < 0 ? "Negative equity" : debtToEquity < 1 ? "Low debt" : "High debt"));
        }
        Double priceToFcf = metric(m, "pfcfShareTTM", "pfcfShareAnnual");
        if (priceToFcf != null) {
            double p = priceToFcf <= 0 ? 0 : priceToFcf < 15 ? 3 : priceToFcf < 25 ? 2 : priceToFcf < 40 ? 1 : 0.5;
            f.add(factor(Part.FUNDAMENTAL, "FREE_CASH_FLOW", "Price/free cash flow (TTM)", round(priceToFcf), p, 3,
                    priceToFcf <= 0 ? "Negative free cash flow" : priceToFcf < 25 ? "Solid free cash flow for its price"
                            : "Expensive on free cash flow"));
        }
        Double roe = metric(m, "roeTTM");
        if (roe != null) {
            double p = roe >= 20 ? 3 : roe >= 10 ? 2 : roe >= 0 ? 1 : 0;
            f.add(factor(Part.FUNDAMENTAL, "ROE", "Return on equity (TTM %)", round(roe), p, 3,
                    roe >= 15 ? "High return on equity" : roe >= 0 ? "Modest return on equity" : "Negative return on equity"));
        }
        Double grossMargin = metric(m, "grossMarginTTM");
        if (grossMargin != null) {
            double p = grossMargin >= 50 ? 3 : grossMargin >= 30 ? 2 : grossMargin >= 15 ? 1 : 0.5;
            f.add(factor(Part.FUNDAMENTAL, "GROSS_MARGIN", "Gross margin (TTM %)", round(grossMargin), p, 3,
                    grossMargin >= 40 ? "High gross margin" : "Thin gross margin"));
        }
        return f;
    }

    private static Double metric(Map<String, BigDecimal> m, String... keys) {
        for (String key : keys) {
            BigDecimal v = m.get(key);
            if (v != null) {
                return v.doubleValue();
            }
        }
        return null;
    }

    // ---- News sentiment (15)

    private Factor sentiment(ScoringInput input) {
        double weighted = 0;
        double weights = 0;
        for (Headline h : input.headlines()) {
            double ageDays = Math.max(0, Duration.between(h.publishedAt(), input.now()).toHours() / 24.0);
            double weight = Math.exp(-ageDays / 3);
            weighted += weight * sentiment.score(h.headline(), h.summary());
            weights += weight;
        }
        double average = weights == 0 ? 0 : weighted / weights;
        double points = 7.5 + 7.5 * average;
        String reason = input.headlines().isEmpty() ? "No recent news (basic keyword sentiment)"
                : "%s news in the last 7 days, %d articles (basic keyword sentiment)".formatted(
                        average > 0.15 ? "Mostly positive" : average < -0.15 ? "Mostly negative" : "Mixed",
                        input.headlines().size());
        return factor(Part.SENTIMENT, "NEWS_SENTIMENT", "News sentiment", round(average), round(points), 15, reason);
    }

    // ---- Helpers

    private static Factor factor(Part part, String code, String name, Double value, double points, double max,
            String reason) {
        return new Factor(part, code, name, value, points, max, Factor.directionOf(points, max), reason);
    }

    private static double pct(double fraction) {
        return round(fraction * 100);
    }

    static double round(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    /** Price arrays for the indicator functions. {@code typical} uses each bar's VWAP when the provider gave one. */
    private record Series(LocalDate[] dates, double[] open, double[] high, double[] low, double[] close,
            double[] volume, double[] typical) {

        static Series of(List<PriceBar> bars) {
            int n = bars.size();
            Series s = new Series(new LocalDate[n], new double[n], new double[n], new double[n], new double[n],
                    new double[n], new double[n]);
            for (int i = 0; i < n; i++) {
                PriceBar b = bars.get(i);
                s.dates[i] = b.date();
                s.open[i] = b.open().doubleValue();
                s.high[i] = b.high().doubleValue();
                s.low[i] = b.low().doubleValue();
                s.close[i] = b.close().doubleValue();
                s.volume[i] = b.volume();
                s.typical[i] = b.vwap() != null ? b.vwap().doubleValue() : (s.high[i] + s.low[i] + s.close[i]) / 3;
            }
            return s;
        }

        int size() {
            return close.length;
        }

        double lastClose() {
            return close[close.length - 1];
        }
    }
}
