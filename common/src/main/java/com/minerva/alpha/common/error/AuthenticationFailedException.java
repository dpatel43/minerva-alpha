package com.minerva.alpha.common.error;

/**
 * The caller could not be authenticated (invalid provider token, invalid or revoked refresh token, ...).
 * Mapped to HTTP 401.
 */
public class AuthenticationFailedException extends RuntimeException {

    public AuthenticationFailedException(String message) {
        super(message);
    }

    public AuthenticationFailedException(String message, Throwable cause) {
        super(message, cause);
    }
}
