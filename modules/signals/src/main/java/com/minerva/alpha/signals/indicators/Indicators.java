package com.minerva.alpha.signals.indicators;

import java.util.Arrays;

/**
 * Technical indicators over daily series (oldest first). Each returns a series of the same length with
 * {@link Double#NaN} where there isn't enough data yet. Pure functions, no state.
 */
public final class Indicators {

    private Indicators() {
    }

    public static double[] sma(double[] x, int period) {
        double[] out = nan(x.length);
        double sum = 0;
        for (int i = 0; i < x.length; i++) {
            sum += x[i];
            if (i >= period) {
                sum -= x[i - period];
            }
            if (i >= period - 1) {
                out[i] = sum / period;
            }
        }
        return out;
    }

    /** Exponential moving average seeded with the SMA of the first {@code period} values. Skips leading NaNs. */
    public static double[] ema(double[] x, int period) {
        double[] out = nan(x.length);
        int start = 0;
        while (start < x.length && Double.isNaN(x[start])) {
            start++;
        }
        if (x.length - start < period) {
            return out;
        }
        double k = 2.0 / (period + 1);
        double seed = 0;
        for (int i = start; i < start + period; i++) {
            seed += x[i];
        }
        int first = start + period - 1;
        out[first] = seed / period;
        for (int i = first + 1; i < x.length; i++) {
            out[i] = x[i] * k + out[i - 1] * (1 - k);
        }
        return out;
    }

    /** Wilder's RSI. 50 when prices haven't moved at all. */
    public static double[] rsi(double[] close, int period) {
        double[] out = nan(close.length);
        if (close.length <= period) {
            return out;
        }
        double gain = 0;
        double loss = 0;
        for (int i = 1; i <= period; i++) {
            double change = close[i] - close[i - 1];
            gain += Math.max(change, 0);
            loss += Math.max(-change, 0);
        }
        gain /= period;
        loss /= period;
        out[period] = rsiValue(gain, loss);
        for (int i = period + 1; i < close.length; i++) {
            double change = close[i] - close[i - 1];
            gain = (gain * (period - 1) + Math.max(change, 0)) / period;
            loss = (loss * (period - 1) + Math.max(-change, 0)) / period;
            out[i] = rsiValue(gain, loss);
        }
        return out;
    }

    private static double rsiValue(double avgGain, double avgLoss) {
        if (avgGain == 0 && avgLoss == 0) {
            return 50;
        }
        if (avgLoss == 0) {
            return 100;
        }
        return 100 - 100 / (1 + avgGain / avgLoss);
    }

    /** MACD line (fast EMA − slow EMA), its signal line and the histogram. */
    public static Macd macd(double[] close, int fast, int slow, int signal) {
        double[] fastEma = ema(close, fast);
        double[] slowEma = ema(close, slow);
        double[] line = nan(close.length);
        for (int i = 0; i < close.length; i++) {
            line[i] = fastEma[i] - slowEma[i];
        }
        double[] signalLine = ema(line, signal);
        double[] histogram = nan(close.length);
        for (int i = 0; i < close.length; i++) {
            histogram[i] = line[i] - signalLine[i];
        }
        return new Macd(line, signalLine, histogram);
    }

    /** Bollinger Bands: SMA ± {@code width} population standard deviations. */
    public static Bands bollinger(double[] close, int period, double width) {
        double[] middle = sma(close, period);
        double[] upper = nan(close.length);
        double[] lower = nan(close.length);
        for (int i = period - 1; i < close.length; i++) {
            double variance = 0;
            for (int j = i - period + 1; j <= i; j++) {
                variance += Math.pow(close[j] - middle[i], 2);
            }
            double sd = Math.sqrt(variance / period);
            upper[i] = middle[i] + width * sd;
            lower[i] = middle[i] - width * sd;
        }
        return new Bands(lower, middle, upper);
    }

    /** Wilder's average true range. */
    public static double[] atr(double[] high, double[] low, double[] close, int period) {
        double[] out = nan(close.length);
        if (close.length <= period) {
            return out;
        }
        double[] tr = new double[close.length];
        for (int i = 1; i < close.length; i++) {
            tr[i] = Math.max(high[i] - low[i],
                    Math.max(Math.abs(high[i] - close[i - 1]), Math.abs(low[i] - close[i - 1])));
        }
        double sum = 0;
        for (int i = 1; i <= period; i++) {
            sum += tr[i];
        }
        out[period] = sum / period;
        for (int i = period + 1; i < close.length; i++) {
            out[i] = (out[i - 1] * (period - 1) + tr[i]) / period;
        }
        return out;
    }

    /** Latest volume divided by the average of the {@code period} days before it; NaN if not enough data. */
    public static double relativeVolume(double[] volume, int period) {
        int last = volume.length - 1;
        if (last < period) {
            return Double.NaN;
        }
        double sum = 0;
        for (int i = last - period; i < last; i++) {
            sum += volume[i];
        }
        return sum == 0 ? Double.NaN : volume[last] / (sum / period);
    }

    /** Volume-weighted average of {@code price} over the last {@code period} days. */
    public static double rollingVwap(double[] price, double[] volume, int period) {
        int last = price.length - 1;
        if (last < period - 1) {
            return Double.NaN;
        }
        double value = 0;
        double vol = 0;
        for (int i = last - period + 1; i <= last; i++) {
            value += price[i] * volume[i];
            vol += volume[i];
        }
        return vol == 0 ? Double.NaN : value / vol;
    }

    /** Lowest low and highest high of the last {@code period} days, including today. */
    public static Range range(double[] high, double[] low, int period) {
        int from = Math.max(0, high.length - period);
        double support = Arrays.stream(low, from, low.length).min().orElse(Double.NaN);
        double resistance = Arrays.stream(high, from, high.length).max().orElse(Double.NaN);
        return new Range(support, resistance);
    }

    /** Return over the last {@code days} trading days, e.g. 0.05 for +5%; NaN if not enough data. */
    public static double returnOver(double[] close, int days) {
        int last = close.length - 1;
        if (last < days || close[last - days] == 0) {
            return Double.NaN;
        }
        return close[last] / close[last - days] - 1;
    }

    public static double last(double[] x) {
        return x.length == 0 ? Double.NaN : x[x.length - 1];
    }

    private static double[] nan(int length) {
        double[] out = new double[length];
        Arrays.fill(out, Double.NaN);
        return out;
    }

    public record Macd(double[] line, double[] signal, double[] histogram) {
    }

    public record Bands(double[] lower, double[] middle, double[] upper) {
    }

    public record Range(double support, double resistance) {
    }
}
