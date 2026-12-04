package com.stockpilot.marketdata.provider;

import com.stockpilot.common.error.UpstreamUnavailableException;

/**
 * The provider refused the request (HTTP 401/403): a wrong API key, or data the plan doesn't include (e.g. today's
 * bars on Massive's free plan). Not retried.
 */
public class ProviderAccessDeniedException extends UpstreamUnavailableException {

    public ProviderAccessDeniedException(String message) {
        super(message);
    }
}
