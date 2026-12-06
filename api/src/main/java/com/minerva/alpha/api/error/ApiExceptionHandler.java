package com.minerva.alpha.api.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import com.minerva.alpha.common.error.AuthenticationFailedException;
import com.minerva.alpha.common.error.InvalidRequestException;
import com.minerva.alpha.common.error.NotFoundException;
import com.minerva.alpha.common.error.PlanLimitExceededException;
import com.minerva.alpha.common.error.PlanUpgradeRequiredException;
import com.minerva.alpha.common.error.UpstreamUnavailableException;

/**
 * Maps exceptions to RFC 9457 problem details. Spring MVC's own exceptions (validation, bad JSON, 405, ...) are
 * handled by {@link ResponseEntityExceptionHandler}.
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler
    ProblemDetail authenticationFailed(AuthenticationFailedException e) {
        log.debug("Authentication failed: {}", e.getMessage());
        return problem(HttpStatus.UNAUTHORIZED, "Authentication failed", e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail notFound(NotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Not found", e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail invalidRequest(InvalidRequestException e) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail planLimitExceeded(PlanLimitExceededException e) {
        return problem(HttpStatus.CONFLICT, "Plan limit reached", e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail planUpgradeRequired(PlanUpgradeRequiredException e) {
        return problem(HttpStatus.FORBIDDEN, "Upgrade required", e.getMessage());
    }

    @ExceptionHandler
    ProblemDetail upstreamUnavailable(UpstreamUnavailableException e) {
        log.warn("Upstream unavailable: {}", e.getMessage(), e);
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "Service unavailable",
                "A required external service is unavailable. Try again shortly.");
    }

    /** E.g. two first-time sign-ins for the same account racing each other. */
    @ExceptionHandler
    ProblemDetail conflict(DataIntegrityViolationException e) {
        log.info("Data integrity conflict: {}", e.getMostSpecificCause().getMessage());
        return problem(HttpStatus.CONFLICT, "Conflict", "The request conflicted with a concurrent change. Retry it.");
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}
