package com.minerva.alpha.signals.backtest;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;

import com.minerva.alpha.common.error.InvalidRequestException;
import com.minerva.alpha.common.market.MarketDataReader;
import com.minerva.alpha.common.market.PriceBar;
import com.minerva.alpha.signals.SignalProperties;
import com.minerva.alpha.signals.scoring.ScoringInput;
import com.minerva.alpha.signals.scoring.ScoringModelV1;
import com.minerva.alpha.signals.scoring.SignalScore;

import tools.jackson.databind.json.JsonMapper;

/**
 * Backtests the scoring model on stored prices. Only the technical and momentum parts are scored: fundamentals and
 * news have no point-in-time history, and using today's values for past days would leak the future into the test.
 * Each day is scored using only the bars up to that day.
 */
@Service
public class BacktestService {

    private static final Logger log = LoggerFactory.getLogger(BacktestService.class);
    private static final double[][] BUCKETS = {{0, 25}, {25, 40}, {40, 60}, {60, 75}, {75, 100.01}};
    /** Bars kept per scoring call: enough for every indicator (252 for the 52-week high). */
    private static final int WINDOW = 260;

    private final MarketDataReader market;
    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final SignalProperties properties;
    private final Clock clock;
    private final ScoringModelV1 model = new ScoringModelV1();

    BacktestService(MarketDataReader market, JdbcClient jdbc, JsonMapper json, SignalProperties properties,
            Clock clock) {
        this.market = market;
        this.jdbc = jdbc;
        this.json = json;
        this.properties = properties;
        this.clock = clock;
    }

    /** Records the run and starts it on a background thread; returns the run id. */
    public long start(BacktestRequest request) {
        if (request.from() == null || request.to() == null || !request.from().isBefore(request.to())) {
            throw new InvalidRequestException("from must be before to");
        }
        if (request.holdDays().stream().anyMatch(d -> d < 1 || d > 120)) {
            throw new InvalidRequestException("holdDays must be between 1 and 120");
        }
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO backtest_runs (model_version, status, parameters, started_at)
                VALUES (:version, 'RUNNING', :parameters, :now)
                """)
                .param("version", ScoringModelV1.VERSION)
                .param("parameters", json.writeValueAsString(request))
                .param("now", utc(clock.instant()))
                .update(key, "id");
        long id = key.getKey().longValue();
        Thread.ofVirtual().name("backtest-" + id).start(() -> run(id, request));
        return id;
    }

    public Optional<Run> find(long id) {
        return jdbc.sql("SELECT id, model_version, status, parameters, report, error, started_at, finished_at "
                + "FROM backtest_runs WHERE id = :id")
                .param("id", id)
                .query((rs, n) -> new Run(rs.getLong("id"), rs.getString("model_version"), rs.getString("status"),
                        json.readTree(rs.getString("parameters")),
                        rs.getString("report") == null ? null : json.readTree(rs.getString("report")),
                        rs.getString("error"),
                        rs.getObject("started_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                        rs.getObject("finished_at", LocalDateTime.class) == null ? null
                                : rs.getObject("finished_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)))
                .optional();
    }

    private void run(long id, BacktestRequest request) {
        try {
            BacktestReport report = backtest(request);
            jdbc.sql("UPDATE backtest_runs SET status = 'DONE', report = :report, finished_at = :now WHERE id = :id")
                    .param("report", json.writeValueAsString(report))
                    .param("now", utc(clock.instant()))
                    .param("id", id)
                    .update();
            log.info("Backtest {} finished: {} symbols", id, report.symbols());
        } catch (RuntimeException e) {
            log.warn("Backtest {} failed", id, e);
            jdbc.sql("UPDATE backtest_runs SET status = 'FAILED', error = :error, finished_at = :now WHERE id = :id")
                    .param("error", truncate(String.valueOf(e.getMessage()), 1000))
                    .param("now", utc(clock.instant()))
                    .param("id", id)
                    .update();
        }
    }

    BacktestReport backtest(BacktestRequest request) {
        int maxHold = Collections.max(request.holdDays());
        LocalDate loadFrom = request.from().minusDays(400);
        LocalDate loadTo = request.to().plusDays(maxHold * 2L + 10);
        List<PriceBar> benchmark = market.bars(properties.benchmark(), loadFrom, loadTo);
        Map<LocalDate, Double> benchmarkClose = new HashMap<>();
        List<LocalDate> benchmarkDates = new ArrayList<>();
        benchmark.forEach(b -> {
            benchmarkClose.put(b.date(), b.close().doubleValue());
            benchmarkDates.add(b.date());
        });

        List<Observation> observations = new ArrayList<>();
        List<String> tickers = market.trackedTickers().stream().filter(t -> !t.equals(properties.benchmark())).toList();
        for (String ticker : tickers) {
            List<PriceBar> bars = market.bars(ticker, loadFrom, loadTo);
            for (int i = ScoringModelV1.MIN_BARS - 1; i < bars.size(); i++) {
                LocalDate date = bars.get(i).date();
                if (date.isBefore(request.from()) || date.isAfter(request.to())) {
                    continue;
                }
                List<PriceBar> window = bars.subList(Math.max(0, i + 1 - WINDOW), i + 1);
                List<PriceBar> benchmarkWindow = benchmark.stream()
                        .filter(b -> !b.date().isAfter(date) && !b.date().isBefore(window.getFirst().date()))
                        .toList();
                SignalScore score = model.score(new ScoringInput(ticker, window, benchmarkWindow, null, null,
                        Instant.EPOCH));
                if (!score.available()) {
                    continue;
                }
                double entry = bars.get(i).close().doubleValue();
                for (int hold : request.holdDays()) {
                    if (i + hold >= bars.size()) {
                        continue;
                    }
                    LocalDate exitDate = bars.get(i + hold).date();
                    double net = bars.get(i + hold).close().doubleValue() / entry - 1 - request.roundTripCost();
                    Double benchmarkReturn = benchmarkReturn(benchmarkClose, benchmarkDates, date, exitDate);
                    observations.add(new Observation(date, hold, score.total(), net,
                            benchmarkReturn == null ? null : net - benchmarkReturn));
                }
            }
        }

        TreeSet<LocalDate> days = new TreeSet<>();
        observations.forEach(o -> days.add(o.date()));
        if (days.isEmpty()) {
            return new BacktestReport(ScoringModelV1.VERSION, "TECHNICAL+MOMENTUM", tickers.size(), null, null);
        }
        LocalDate cutoff = new ArrayList<>(days).get((int) Math.floor((days.size() - 1) * 0.7));
        return new BacktestReport(ScoringModelV1.VERSION, "TECHNICAL+MOMENTUM", tickers.size(),
                period(observations, request.holdDays(), days.first(), cutoff),
                cutoff.equals(days.last()) ? null
                        : period(observations, request.holdDays(), days.higher(cutoff), days.last()));
    }

    private static Double benchmarkReturn(Map<LocalDate, Double> close, List<LocalDate> dates, LocalDate from,
            LocalDate to) {
        Double start = close.get(from);
        Double end = close.get(to);
        if (start == null || end == null) {
            return null;
        }
        return end / start - 1;
    }

    private static BacktestReport.Period period(List<Observation> all, List<Integer> holdDays, LocalDate from,
            LocalDate to) {
        Map<Integer, List<BacktestReport.Bucket>> byHold = new LinkedHashMap<>();
        for (int hold : holdDays) {
            List<BacktestReport.Bucket> buckets = new ArrayList<>();
            for (double[] range : BUCKETS) {
                List<Observation> in = all.stream()
                        .filter(o -> o.hold() == hold && !o.date().isBefore(from) && !o.date().isAfter(to)
                                && o.score() >= range[0] && o.score() < range[1])
                        .toList();
                buckets.add(bucket("%d-%d".formatted((int) range[0], (int) Math.min(100, range[1])), in));
            }
            byHold.put(hold, buckets);
        }
        return new BacktestReport.Period(from, to, byHold);
    }

    private static BacktestReport.Bucket bucket(String name, List<Observation> in) {
        if (in.isEmpty()) {
            return new BacktestReport.Bucket(name, 0, null, null, null, null, null);
        }
        double[] returns = in.stream().mapToDouble(Observation::netReturn).sorted().toArray();
        List<Double> excess = in.stream().map(Observation::excessReturn).filter(x -> x != null).toList();
        double median = returns.length % 2 == 1 ? returns[returns.length / 2]
                : (returns[returns.length / 2 - 1] + returns[returns.length / 2]) / 2;
        return new BacktestReport.Bucket(name, in.size(),
                percent(java.util.Arrays.stream(returns).average().orElse(0)),
                percent(median),
                excess.isEmpty() ? null : percent(excess.stream().mapToDouble(Double::doubleValue).average().orElse(0)),
                excess.isEmpty() ? null : round(excess.stream().filter(x -> x > 0).count() / (double) excess.size()),
                percent(returns[0]));
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static double percent(double fraction) {
        return round(fraction * 100);
    }

    private static double round(double value) {
        return Math.round(value * 100) / 100.0;
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private record Observation(LocalDate date, int hold, double score, double netReturn, Double excessReturn) {
    }

    public record Run(long id, String modelVersion, String status, Object parameters, Object report, String error,
            Instant startedAt, Instant finishedAt) {
    }
}
