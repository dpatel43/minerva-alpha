package com.minerva.alpha.signals.sentiment;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class KeywordSentimentScorerTest {

    private final KeywordSentimentScorer scorer = new KeywordSentimentScorer();

    @Test
    void positiveAndNegativeHeadlines() {
        assertThat(scorer.score("Apple beats estimates and raises guidance", null)).isEqualTo(1.0);
        assertThat(scorer.score("Analyst downgrade as lawsuit widens", null)).isEqualTo(-1.0);
    }

    @Test
    void negationFlipsAPhrase() {
        assertThat(scorer.score("Company did not beat estimates", null)).isEqualTo(-1.0);
    }

    @Test
    void headlineCountsTwiceTheSummary() {
        // headline +2, summary -1 -> (2 - 1) / 3
        assertThat(scorer.score("Revenue surges", "But a recall looms")).isEqualTo(1.0 / 3);
    }

    @Test
    void noMatchesIsNeutral() {
        assertThat(scorer.score("Company holds annual meeting", "")).isZero();
        assertThat(scorer.score(null, null)).isZero();
    }
}
