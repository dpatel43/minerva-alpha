package com.minerva.alpha.common.error;

/**
 * The request is malformed (e.g. an invalid ticker or date range). Mapped to HTTP 400.
 */
public class InvalidRequestException extends RuntimeException {

    public InvalidRequestException(String message) {
        super(message);
    }
}
