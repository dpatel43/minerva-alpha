package com.minerva.alpha.alerts;

import java.math.BigDecimal;
import java.math.RoundingMode;

final class Decimals {

    private Decimals() {
    }

    /** Drops trailing zeros without switching to exponent notation (200.000000 → 200, not 2E+2). */
    static BigDecimal trim(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal trimmed = value.stripTrailingZeros();
        return trimmed.scale() < 0 ? trimmed.setScale(0) : trimmed;
    }

    /** "$1,234.50": two decimals, or up to four below $1. */
    static String money(BigDecimal value) {
        int scale = value.abs().compareTo(BigDecimal.ONE) < 0 ? 4 : 2;
        return "$" + String.format(java.util.Locale.US, "%,." + scale + "f", value.setScale(scale, RoundingMode.HALF_UP));
    }

    static String score(BigDecimal value) {
        return trim(value.setScale(1, RoundingMode.HALF_UP)).toPlainString();
    }

    /** "5", "5.2": one decimal at most, without the % sign. */
    static String percent(BigDecimal value) {
        return score(value);
    }
}
