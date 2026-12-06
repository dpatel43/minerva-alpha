package com.minerva.alpha.common.signal;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Map;

/** Lets modules read the latest opportunity scores without depending on the signals module. */
public interface ScoreLookup {

    /** Latest score total (0 to 100) and label per ticker; tickers without a score are left out. */
    Map<String, LatestScore> latest(Collection<String> tickers);

    record LatestScore(BigDecimal total, String label) {
    }
}
