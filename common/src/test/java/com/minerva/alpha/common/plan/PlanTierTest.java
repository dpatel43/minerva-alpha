package com.minerva.alpha.common.plan;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PlanTierTest {

    @Test
    void higherTiersIncludeLowerOnes() {
        assertThat(PlanTier.PREMIUM.includes(PlanTier.PRO)).isTrue();
        assertThat(PlanTier.PRO.includes(PlanTier.PRO)).isTrue();
        assertThat(PlanTier.PRO.includes(PlanTier.FREE)).isTrue();
        assertThat(PlanTier.FREE.includes(PlanTier.PRO)).isFalse();
        assertThat(PlanTier.PRO.includes(PlanTier.PREMIUM)).isFalse();
    }
}
