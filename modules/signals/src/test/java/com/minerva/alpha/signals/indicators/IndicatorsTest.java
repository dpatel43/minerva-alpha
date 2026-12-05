package com.minerva.alpha.signals.indicators;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

class IndicatorsTest {

    private static double[] range(int from, int to) {
        double[] x = new double[to - from + 1];
        for (int i = 0; i < x.length; i++) {
            x[i] = from + i;
        }
        return x;
    }

    private static double[] constant(double value, int n) {
        double[] x = new double[n];
        java.util.Arrays.fill(x, value);
        return x;
    }

    @Test
    void smaAveragesTheWindow() {
        double[] sma = Indicators.sma(range(1, 10), 3);
        assertThat(sma[1]).isNaN();
        assertThat(sma[2]).isEqualTo(2.0);
        assertThat(sma[9]).isEqualTo(9.0);
    }

    @Test
    void emaIsSeededWithSmaThenSmoothed() {
        double[] ema = Indicators.ema(new double[] {1, 2, 3, 4, 5}, 3);
        assertThat(ema[1]).isNaN();
        assertThat(ema[2]).isEqualTo(2.0); // SMA of 1,2,3
        assertThat(ema[3]).isEqualTo(3.0); // 4*0.5 + 2*0.5
        assertThat(ema[4]).isEqualTo(4.0);
        assertThat(Indicators.last(Indicators.ema(constant(7, 50), 9))).isCloseTo(7.0, within(1e-9));
    }

    @Test
    void rsiIsHundredWhenOnlyRisingAndFiftyWhenFlatOrAlternating() {
        assertThat(Indicators.last(Indicators.rsi(range(1, 30), 14))).isEqualTo(100.0);
        assertThat(Indicators.last(Indicators.rsi(constant(5, 30), 14))).isEqualTo(50.0);
        double[] alternating = new double[31];
        for (int i = 0; i < alternating.length; i++) {
            alternating[i] = i % 2 == 0 ? 10 : 11;
        }
        assertThat(Indicators.rsi(alternating, 14)[30]).isCloseTo(50.0, within(5.0));
        assertThat(Indicators.rsi(range(1, 14), 14)).containsOnly(Double.NaN);
    }

    @Test
    void rsiMatchesHandCalculation() {
        // 14 changes: 7 gains of +2 and 7 losses of -1 -> avg gain 1, avg loss 0.5 -> RS 2 -> RSI 66.67
        double[] close = new double[15];
        close[0] = 100;
        for (int i = 1; i < close.length; i++) {
            close[i] = close[i - 1] + (i % 2 == 1 ? 2 : -1);
        }
        assertThat(Indicators.rsi(close, 14)[14]).isCloseTo(66.667, within(0.01));
    }

    @Test
    void macdIsZeroForFlatPrices() {
        Indicators.Macd macd = Indicators.macd(constant(50, 60), 12, 26, 9);
        assertThat(Indicators.last(macd.line())).isZero();
        assertThat(Indicators.last(macd.signal())).isZero();
        assertThat(macd.signal()[32]).isNaN(); // needs 26 + 9 - 1 values
        assertThat(macd.signal()[33]).isZero();
    }

    @Test
    void bollingerBandsUsePopulationStandardDeviation() {
        double[] close = {2, 4, 4, 4, 5, 5, 7, 9}; // mean 5, population sd 2
        Indicators.Bands bands = Indicators.bollinger(close, 8, 2);
        assertThat(Indicators.last(bands.middle())).isEqualTo(5.0);
        assertThat(Indicators.last(bands.upper())).isEqualTo(9.0);
        assertThat(Indicators.last(bands.lower())).isEqualTo(1.0);
    }

    @Test
    void atrOfConstantRange() {
        double[] close = constant(10, 30);
        assertThat(Indicators.last(Indicators.atr(constant(11, 30), constant(9, 30), close, 14))).isEqualTo(2.0);
    }

    @Test
    void volumePriceAndReturns() {
        double[] volume = constant(100, 21);
        volume[20] = 300;
        assertThat(Indicators.relativeVolume(volume, 20)).isEqualTo(3.0);
        assertThat(Indicators.rollingVwap(new double[] {10, 20}, new double[] {1, 3}, 2)).isEqualTo(17.5);
        assertThat(Indicators.returnOver(new double[] {100, 105, 110}, 2)).isCloseTo(0.10, within(1e-9));
        assertThat(Indicators.returnOver(new double[] {100}, 2)).isNaN();
        Indicators.Range range = Indicators.range(new double[] {5, 9, 7}, new double[] {1, 3, 2}, 2);
        assertThat(range.support()).isEqualTo(2.0);
        assertThat(range.resistance()).isEqualTo(9.0);
    }
}
