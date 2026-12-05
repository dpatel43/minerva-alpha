package com.minerva.alpha.marketdata;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;

import com.minerva.alpha.marketdata.provider.ProviderClient;
import com.minerva.alpha.marketdata.provider.ProviderThrottle;
import com.minerva.alpha.marketdata.provider.finnhub.FinnhubClient;
import com.minerva.alpha.marketdata.provider.massive.MassiveClient;

/** Provider clients. Swap a provider by registering a different bean for its interfaces. */
@Configuration(proxyBeanMethods = false)
class MarketDataConfiguration {

    private static final Logger log = LoggerFactory.getLogger(MarketDataConfiguration.class);

    @Bean
    MassiveClient massiveClient(MarketDataProperties properties, RestClient.Builder builder,
            ProviderThrottle throttle) {
        MarketDataProperties.Provider massive = properties.massive();
        warnIfMissing(MassiveClient.NAME, "MASSIVE_API_KEY", massive);
        RestClient rest = builder.clone()
                .baseUrl(massive.baseUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + nullToEmpty(massive.apiKey()))
                .build();
        return new MassiveClient(new ProviderClient(MassiveClient.NAME, rest, throttle, massive.callsPerMinute(),
                properties.retry()), massive.configured());
    }

    @Bean
    FinnhubClient finnhubClient(MarketDataProperties properties, RestClient.Builder builder,
            ProviderThrottle throttle) {
        MarketDataProperties.Provider finnhub = properties.finnhub();
        warnIfMissing(FinnhubClient.NAME, "FINNHUB_API_KEY", finnhub);
        RestClient rest = builder.clone()
                .baseUrl(finnhub.baseUrl())
                .defaultHeader("X-Finnhub-Token", nullToEmpty(finnhub.apiKey()))
                .build();
        return new FinnhubClient(new ProviderClient(FinnhubClient.NAME, rest, throttle, finnhub.callsPerMinute(),
                properties.retry()), finnhub.configured());
    }

    private static void warnIfMissing(String name, String variable, MarketDataProperties.Provider provider) {
        if (!provider.configured()) {
            log.warn("No {} API key ({}): {} data won't be loaded", name, variable, name);
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
