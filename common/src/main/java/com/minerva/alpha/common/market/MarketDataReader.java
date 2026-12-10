package com.minerva.alpha.common.market;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Read-only access to stored market data for other modules (e.g. signals), without depending on the market data
 * module. Never calls a provider.
 */
public interface MarketDataReader {

    /** Daily bars from {@code from} to {@code to} inclusive, oldest first. */
    List<PriceBar> bars(String ticker, LocalDate from, LocalDate to);

    /**
     * Key financial figures by name: Finnhub's metric names (e.g. {@code peTTM}, {@code epsGrowthTTMYoy}), with the
     * stored columns filling gaps. Empty if none are stored.
     */
    Map<String, BigDecimal> fundamentals(String ticker);

    /** Articles published since {@code since}, newest first. */
    List<Headline> headlines(String ticker, Instant since);

    /** Symbols that get data, in ticker order. */
    List<String> trackedTickers();

    /** The company's name and industry from its stored profile, if there is one. */
    Optional<Company> company(String ticker);

    record Company(String name, String industry) {
    }
}
