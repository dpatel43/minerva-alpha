package com.minerva.alpha.signals.scoring;

/** The four parts of the opportunity score and their maximum points (adding up to 100). */
public enum Part {
    TECHNICAL(40),
    FUNDAMENTAL(30),
    MOMENTUM(15),
    SENTIMENT(15);

    private final int maxPoints;

    Part(int maxPoints) {
        this.maxPoints = maxPoints;
    }

    public int maxPoints() {
        return maxPoints;
    }
}
