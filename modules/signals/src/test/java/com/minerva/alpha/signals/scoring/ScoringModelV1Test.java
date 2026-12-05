package com.minerva.alpha.signals.scoring;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.minerva.alpha.common.market.Headline;
import com.minerva.alpha.common.market.PriceBar;

class ScoringModelV1Test {

    private static final Instant NOW = Instant.parse("2026-12-04T12:00:00Z");
    private final ScoringModelV1 model = new ScoringModelV1();

    /** {@code n} daily bars, compounding {@code dailyChange} with a small zig-zag so indicators have movement. */
    static List<PriceBar> bars(int n, double dailyChange) {
        List<PriceBar> bars = new ArrayList<>();
        LocalDate date = LocalDate.of(2026, 12, 3).minusDays(n);
        double price = 100;
        for (int i = 0; i < n; i++) {
            price *= 1 + dailyChange + (i % 2 == 0 ? 0.004 : -0.004);
            BigDecimal close = BigDecimal.valueOf(price);
            bars.add(new PriceBar(date.plusDays(i), close, BigDecimal.valueOf(price * 1.01),
                    BigDecimal.valueOf(price * 0.99), close, 1_000_000, null));
        }
        return bars;
    }

    private static Map<String, BigDecimal> strongFundamentals() {
        return Map.of("revenueGrowthTTMYoy", BigDecimal.valueOf(25), "epsGrowthTTMYoy", BigDecimal.valueOf(30),
                "peTTM", BigDecimal.valueOf(12), "psTTM", BigDecimal.valueOf(1.5),
                "totalDebt/totalEquityQuarterly", BigDecimal.valueOf(0.3), "pfcfShareTTM", BigDecimal.valueOf(10),
                "roeTTM", BigDecimal.valueOf(25), "grossMarginTTM", BigDecimal.valueOf(60));
    }

    @Test
    void steadyUptrendScoresBullish() {
        SignalScore score = model.score(new ScoringInput("UP", bars(300, 0.004), bars(300, 0.001),
                strongFundamentals(), List.of(new Headline(1, "Company beats estimates", null, NOW)), NOW));

        assertThat(score.available()).isTrue();
        assertThat(score.total()).isGreaterThanOrEqualTo(75);
        assertThat(score.label()).isEqualTo("STRONG_BULLISH_SETUP");
        assertThat(score.parts().get(Part.FUNDAMENTAL).score()).isEqualTo(30.0);
        assertThat(score.factors()).anySatisfy(f -> {
            assertThat(f.code()).isEqualTo("TREND");
            assertThat(f.points()).isEqualTo(12.0);
        });
        assertThat(score.factors()).anySatisfy(f -> {
            assertThat(f.code()).isEqualTo("RELATIVE_STRENGTH");
            assertThat(f.direction()).isEqualTo(Factor.Direction.POSITIVE);
        });
        assertThat(score.volatilityPercent()).isPositive();
    }

    @Test
    void steadyDowntrendScoresBearish() {
        SignalScore score = model.score(new ScoringInput("DOWN", bars(300, -0.004), bars(300, 0.001), Map.of(),
                List.of(new Headline(1, "Shares plunge after guidance cut and downgrade", null, NOW)), NOW));

        assertThat(score.total()).isLessThan(40);
        assertThat(score.label()).isIn("BEARISH", "STRONG_BEARISH");
    }

    @Test
    void tooLittleHistoryGivesNoScore() {
        SignalScore score = model.score(new ScoringInput("NEW", bars(59, 0.001), List.of(), Map.of(), List.of(), NOW));

        assertThat(score.available()).isFalse();
        assertThat(score.unavailableReason()).contains("59 of 60");
    }

    @Test
    void missingPartsAreLeftOutAndTheTotalIsScaled() {
        SignalScore score = model.score(new ScoringInput("X", bars(120, 0.002), List.of(), Map.of(
                "peTTM", BigDecimal.valueOf(20)), List.of(), NOW));

        assertThat(score.parts().get(Part.FUNDAMENTAL).score()).isNull(); // 1 of 8 factors
        assertThat(score.parts().get(Part.FUNDAMENTAL).factorsAvailable()).isEqualTo(1);
        assertThat(score.factors()).noneMatch(f -> f.code().equals("TREND")); // needs 200 bars
        assertThat(score.factors()).noneMatch(f -> f.code().equals("RELATIVE_STRENGTH")); // no benchmark
        assertThat(score.total()).isBetween(0.0, 100.0);
        assertThat(score.parts().get(Part.SENTIMENT).score()).isEqualTo(7.5); // no news = neutral
    }

    @Test
    void backtestInputsScoreOnlyTechnicalAndMomentum() {
        SignalScore score = model.score(new ScoringInput("X", bars(260, 0.003), bars(260, 0.001), null, null, NOW));

        assertThat(score.parts().get(Part.FUNDAMENTAL).score()).isNull();
        assertThat(score.parts().get(Part.SENTIMENT).score()).isNull();
        assertThat(score.factors()).allMatch(f -> f.part() == Part.TECHNICAL || f.part() == Part.MOMENTUM);
    }

    @Test
    void rsiPointsFavourBullishMomentumOverOverbought() {
        assertThat(ScoringModelV1.rsiPoints(29)).isEqualTo(3);
        assertThat(ScoringModelV1.rsiPoints(30)).isEqualTo(2);
        assertThat(ScoringModelV1.rsiPoints(60)).isEqualTo(6);
        assertThat(ScoringModelV1.rsiPoints(70)).isEqualTo(2);
    }

    @Test
    void labels() {
        assertThat(SignalScore.labelFor(75)).isEqualTo("STRONG_BULLISH_SETUP");
        assertThat(SignalScore.labelFor(74.99)).isEqualTo("BULLISH");
        assertThat(SignalScore.labelFor(40)).isEqualTo("NEUTRAL");
        assertThat(SignalScore.labelFor(25)).isEqualTo("BEARISH");
        assertThat(SignalScore.labelFor(24.99)).isEqualTo("STRONG_BEARISH");
    }
}
