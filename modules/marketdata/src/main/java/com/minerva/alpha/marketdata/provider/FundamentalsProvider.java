package com.minerva.alpha.marketdata.provider;

import java.util.Optional;

/** Company profiles and key financial figures. */
public interface FundamentalsProvider {

    boolean isConfigured();

    Optional<CompanyProfile> profile(String ticker);

    Optional<KeyMetrics> metrics(String ticker);
}
