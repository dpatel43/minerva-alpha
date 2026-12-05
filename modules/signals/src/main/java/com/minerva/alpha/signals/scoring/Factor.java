package com.minerva.alpha.signals.scoring;

/**
 * One scored input, e.g. RSI. {@code value} is the raw figure (may be null), {@code reason} a short plain-English note
 * for the app and for Phase 4's AI explanation.
 */
public record Factor(
        Part part,
        String code,
        String name,
        Double value,
        double points,
        double maxPoints,
        Direction direction,
        String reason) {

    public enum Direction {
        POSITIVE,
        NEUTRAL,
        NEGATIVE
    }

    static Direction directionOf(double points, double maxPoints) {
        double share = points / maxPoints;
        return share >= 0.66 ? Direction.POSITIVE : share <= 0.34 ? Direction.NEGATIVE : Direction.NEUTRAL;
    }
}
