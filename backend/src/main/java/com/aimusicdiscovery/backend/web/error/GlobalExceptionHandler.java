package com.aimusicdiscovery.backend.web.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiError> handleApiException(ApiException ex) {
        // Client errors (4xx - invalid state, validation, not-found) are
        // expected outcomes and logged at INFO for visibility without alarm.
        // Upstream/server-side failures (5xx, e.g. Spotify itself erroring)
        // are logged at WARN since they indicate something worth a look.
        boolean noteworthy = ex.getStatus().is5xxServerError() || "SPOTIFY_UPSTREAM_ERROR".equals(ex.getCode());
        if (noteworthy) {
            // Full stack trace so this can be traced back to the exact calling
            // code, not just the message - upstream failures are worth that.
            log.warn("Handled API exception: {} {}", ex.getCode(), ex.getMessage(), ex);
        } else {
            log.info("Handled API exception: {} {}", ex.getCode(), ex.getMessage());
        }
        ApiError body = ApiError.of(ex.getStatus().value(), ex.getCode(), ex.getMessage(), ex.getRetryAfterSeconds());
        return ResponseEntity.status(ex.getStatus()).body(body);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex) {
        // Never swallow the real cause - the response body intentionally hides
        // it from the client, but it must still be visible in the server logs.
        log.error("Unhandled exception", ex);
        ApiError body = ApiError.of(
            HttpStatus.INTERNAL_SERVER_ERROR.value(),
            "INTERNAL_ERROR",
            "An unexpected error occurred.");
        return ResponseEntity.internalServerError().body(body);
    }
}
