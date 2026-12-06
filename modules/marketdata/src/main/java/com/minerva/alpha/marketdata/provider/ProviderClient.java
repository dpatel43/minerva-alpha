package com.minerva.alpha.marketdata.provider;

import java.net.URI;
import java.time.Duration;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriBuilder;

import com.minerva.alpha.common.error.UpstreamUnavailableException;
import com.minerva.alpha.marketdata.MarketDataProperties;

/**
 * HTTP GETs to one provider: waits for the call limits (by {@link CallPriority}), retries 429/5xx/connection
 * errors, maps 401/403 to {@link ProviderAccessDeniedException} and 404 to {@code null}.
 */
public final class ProviderClient {

    private static final Logger log = LoggerFactory.getLogger(ProviderClient.class);

    private final String name;
    private final RestClient rest;
    private final ProviderThrottle throttle;
    private final MarketDataProperties.Provider limits;
    private final MarketDataProperties.Retry retry;

    public ProviderClient(String name, RestClient rest, ProviderThrottle throttle, MarketDataProperties.Provider limits,
            MarketDataProperties.Retry retry) {
        this.name = name;
        this.rest = rest;
        this.throttle = throttle;
        this.limits = limits;
        this.retry = retry;
    }

    /** A background call, waiting up to {@code background-max-wait} for the limit. */
    public <T> T get(Function<UriBuilder, URI> uri, Class<T> type) {
        return get(uri, ParameterizedTypeReference.forType(type), CallPriority.BACKGROUND);
    }

    /** A background call, waiting up to {@code background-max-wait} for the limit. */
    public <T> T get(Function<UriBuilder, URI> uri, ParameterizedTypeReference<T> type) {
        return get(uri, type, CallPriority.BACKGROUND);
    }

    /** Waits up to the priority's configured max wait for the limit. */
    public <T> T get(Function<UriBuilder, URI> uri, ParameterizedTypeReference<T> type, CallPriority priority) {
        return get(uri, type, priority,
                priority == CallPriority.INTERACTIVE ? limits.interactiveMaxWait() : limits.backgroundMaxWait());
    }

    public <T> T get(Function<UriBuilder, URI> uri, ParameterizedTypeReference<T> type, CallPriority priority,
            Duration maxWait) {
        for (int attempt = 1; ; attempt++) {
            throttle.acquire(name, limits, priority, maxWait);
            try {
                return rest.get().uri(uri).retrieve().body(type);
            } catch (HttpStatusCodeException e) {
                HttpStatus status = HttpStatus.resolve(e.getStatusCode().value());
                if (status == HttpStatus.NOT_FOUND) {
                    return null;
                }
                if (status == HttpStatus.UNAUTHORIZED || status == HttpStatus.FORBIDDEN) {
                    throw new ProviderAccessDeniedException(
                            "%s refused the request (%s): %s".formatted(name, e.getStatusCode(), e.getResponseBodyAsString()));
                }
                boolean retryable = status == HttpStatus.TOO_MANY_REQUESTS || e.getStatusCode().is5xxServerError();
                if (!retryable) {
                    throw new UpstreamUnavailableException("%s returned %s".formatted(name, e.getStatusCode()), e);
                }
                backOffOrFail(attempt, e);
            } catch (ResourceAccessException e) {
                backOffOrFail(attempt, e);
            }
        }
    }

    private void backOffOrFail(int attempt, RuntimeException cause) {
        if (attempt >= retry.maxAttempts()) {
            throw new UpstreamUnavailableException("%s unavailable after %d attempts".formatted(name, attempt), cause);
        }
        Duration wait = retry.backoff().multipliedBy(attempt);
        log.info("{} call failed ({}), retrying in {} ms", name, cause.getMessage(), wait.toMillis());
        try {
            Thread.sleep(wait);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UpstreamUnavailableException("Interrupted while retrying " + name, e);
        }
    }
}
