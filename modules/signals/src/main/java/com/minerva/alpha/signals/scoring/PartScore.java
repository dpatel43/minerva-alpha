package com.minerva.alpha.signals.scoring;

/**
 * A part's score out of {@code maxPoints}, scaled up from the factors that had data. {@code score} is null when too
 * few factors had data (or the part wasn't scored, e.g. fundamentals in backtests).
 */
public record PartScore(Double score, int maxPoints, int factorsAvailable, int factorsTotal) {
}
