package com.minerva.alpha.ai;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;

/** The Anthropic client, only when AI analysis is on. The SDK retries rate limits and overloads itself. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty("minerva-alpha.ai.enabled")
class AnthropicConfiguration {

    @Bean(destroyMethod = "close")
    AnthropicClient anthropicClient(AiProperties properties) {
        return AnthropicOkHttpClient.builder()
                .apiKey(properties.apiKey())
                .baseUrl(properties.baseUrl())
                .timeout(properties.timeout())
                .maxRetries(2)
                .build();
    }
}
