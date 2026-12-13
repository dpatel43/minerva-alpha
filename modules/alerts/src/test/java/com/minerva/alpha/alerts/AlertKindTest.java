package com.minerva.alpha.alerts;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import com.minerva.alpha.common.plan.PlanTier;

class AlertKindTest {

    @Test
    void percentKindsArePercentAlertsOnTheFreePlanThatRepeatDaily() {
        for (AlertKind kind : new AlertKind[] {AlertKind.PERCENT_UP, AlertKind.PERCENT_DOWN}) {
            assertThat(kind.isPercent()).isTrue();
            assertThat(kind.isPrice()).isFalse();
            assertThat(kind.isScore()).isFalse();
            assertThat(kind.repeats()).isTrue();
            assertThat(kind.needsThreshold()).isTrue();
            assertThat(kind.minimumPlan()).isEqualTo(PlanTier.FREE);
        }
    }

    @Test
    void scoreKindsStillNeedProAndPriceKindsStayFree() {
        assertThat(AlertKind.SCORE_ABOVE.isScore()).isTrue();
        assertThat(AlertKind.SCORE_BELOW.isScore()).isTrue();
        assertThat(AlertKind.LABEL_CHANGE.isScore()).isTrue();
        assertThat(AlertKind.SCORE_ABOVE.minimumPlan()).isEqualTo(PlanTier.PRO);
        assertThat(AlertKind.LABEL_CHANGE.minimumPlan()).isEqualTo(PlanTier.PRO);
        assertThat(AlertKind.PRICE_ABOVE.minimumPlan()).isEqualTo(PlanTier.FREE);
        assertThat(AlertKind.PRICE_BELOW.isPrice()).isTrue();
    }

    @Test
    void scoreMoveKindsNeedProAndRepeat() {
        for (AlertKind kind : new AlertKind[] {AlertKind.SCORE_RISES_BY, AlertKind.SCORE_FALLS_BY}) {
            assertThat(kind.isScoreMove()).isTrue();
            assertThat(kind.isScore()).isTrue();
            assertThat(kind.isPrice()).isFalse();
            assertThat(kind.repeats()).isTrue();
            assertThat(kind.needsThreshold()).isTrue();
            assertThat(kind.minimumPlan()).isEqualTo(PlanTier.PRO);
        }
        assertThat(AlertKind.SCORE_ABOVE.isScoreMove()).isFalse();
        assertThat(AlertKind.SCORE_ABOVE.repeats()).isFalse();
    }

    @Test
    void changePercentIsTheMoveFromThePreviousClose() {
        assertThat(AlertEvaluator.changePercent(new BigDecimal("100"), new BigDecimal("106")))
                .isEqualByComparingTo("6");
        assertThat(AlertEvaluator.changePercent(new BigDecimal("100"), new BigDecimal("95.5")))
                .isEqualByComparingTo("-4.5");
        assertThat(AlertEvaluator.changePercent(new BigDecimal("3"), new BigDecimal("4")))
                .isEqualByComparingTo("33.3333");
    }

    @Test
    void changePercentHasNoAnswerWithoutAPositiveReference() {
        assertThat(AlertEvaluator.changePercent(null, new BigDecimal("10"))).isNull();
        assertThat(AlertEvaluator.changePercent(BigDecimal.ZERO, new BigDecimal("10"))).isNull();
    }

    @Test
    void percentsPrintWithAtMostOneDecimal() {
        assertThat(Decimals.percent(new BigDecimal("6.0000"))).isEqualTo("6");
        assertThat(Decimals.percent(new BigDecimal("4.5"))).isEqualTo("4.5");
        assertThat(Decimals.percent(new BigDecimal("33.3333"))).isEqualTo("33.3");
    }
}
