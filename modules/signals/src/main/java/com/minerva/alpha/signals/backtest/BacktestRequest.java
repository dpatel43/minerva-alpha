package com.minerva.alpha.signals.backtest;

import java.time.LocalDate;
import java.util.List;

/**
 * @param holdDays    trading days each signal is held
 * @param costBps     trading cost per side, in basis points (0.01%)
 * @param slippageBps slippage per side, in basis points
 */
public record BacktestRequest(LocalDate from, LocalDate to, List<Integer> holdDays, double costBps,
        double slippageBps) {

    public static final List<Integer> DEFAULT_HOLD_DAYS = List.of(5, 20);

    public BacktestRequest {
        holdDays = holdDays == null || holdDays.isEmpty() ? DEFAULT_HOLD_DAYS : List.copyOf(holdDays);
    }

    /** Round trip (buy and sell) cost as a fraction. */
    double roundTripCost() {
        return 2 * (costBps + slippageBps) / 10_000;
    }
}
