package com.aimusicdiscovery.backend.web.error;

import java.time.Instant;

public record ApiError(
    Instant timestamp,
    int status,
    String code,
    String message,
    Long retryAfterSeconds
) {
    public static ApiError of(int status, String code, String message) {
        return new ApiError(Instant.now(), status, code, message, null);
    }

    public static ApiError of(int status, String code, String message, Long retryAfterSeconds) {
        return new ApiError(Instant.now(), status, code, message, retryAfterSeconds);
    }
}
