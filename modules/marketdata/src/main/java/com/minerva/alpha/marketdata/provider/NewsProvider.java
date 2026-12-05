package com.minerva.alpha.marketdata.provider;

import java.time.LocalDate;
import java.util.List;

/** Company news. */
public interface NewsProvider {

    boolean isConfigured();

    List<NewsArticle> companyNews(String ticker, LocalDate from, LocalDate to);
}
