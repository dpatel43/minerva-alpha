package com.minerva.alpha.alerts;

import java.util.Locale;

/** Setup labels in words: STRONG_BULLISH_SETUP → "strong bullish setup". */
final class Labels {

    private Labels() {
    }

    static String describe(String label) {
        return label == null ? "no setup" : label.toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
