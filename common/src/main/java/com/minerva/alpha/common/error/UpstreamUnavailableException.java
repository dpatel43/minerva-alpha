package com.minerva.alpha.common.error;

/**
 * An external dependency (e.g. an identity provider's key endpoint) could not be reached. Mapped to HTTP 503.
 */
public class UpstreamUnavailableException extends RuntimeException {

    public UpstreamUnavailableException(String message) {
        super(message);
    }

    public UpstreamUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
