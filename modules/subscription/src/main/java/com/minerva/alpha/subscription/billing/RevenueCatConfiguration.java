package com.minerva.alpha.subscription.billing;

import java.net.http.HttpClient;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.minerva.alpha.subscription.BillingProperties;

@Configuration(proxyBeanMethods = false)
class RevenueCatConfiguration {

    @Bean
    RevenueCatClient revenueCatClient(BillingProperties properties, RestClient.Builder builder) {
        BillingProperties.RevenueCat rc = properties.revenuecat();
        HttpClient http = HttpClient.newBuilder().connectTimeout(rc.timeout()).build();
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(http);
        requests.setReadTimeout(rc.timeout());
        return new RevenueCatClient(builder.clone()
                .baseUrl(rc.baseUrl())
                .requestFactory(requests)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + (rc.apiKey() == null ? "" : rc.apiKey()))
                .build());
    }
}
