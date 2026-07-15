package com.aimusicdiscovery.backend.web.error;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void handleApiException_mapsStatusCodeMessageAndRetryAfterToTheErrorEnvelope() {
        ApiException ex = new ApiException(
            HttpStatus.TOO_MANY_REQUESTS, "SPOTIFY_RATE_LIMITED", "Spotify temporarily limited this request.", 30L);

        ResponseEntity<ApiError> response = handler.handleApiException(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(429);
        assertThat(response.getBody().code()).isEqualTo("SPOTIFY_RATE_LIMITED");
        assertThat(response.getBody().message()).isEqualTo("Spotify temporarily limited this request.");
        assertThat(response.getBody().retryAfterSeconds()).isEqualTo(30L);
    }

    @Test
    void handleApiException_omitsRetryAfterWhenNotApplicable() {
        ApiException ex = new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Playlist not found.");

        ResponseEntity<ApiError> response = handler.handleApiException(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().retryAfterSeconds()).isNull();
    }

    @Test
    void handleApiException_handlesA5xxCodeTheSameWayAsA4xx_onlyLoggingLevelDiffers() {
        ApiException ex = new ApiException(
            HttpStatus.BAD_GATEWAY, "RECOMMENDATION_SERVICE_UNAVAILABLE", "The recommendation service is unavailable.");

        ResponseEntity<ApiError> response = handler.handleApiException(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response.getBody().code()).isEqualTo("RECOMMENDATION_SERVICE_UNAVAILABLE");
    }

    @Test
    void handleUnexpected_returns500WithAGenericMessage_neverLeaksTheRealExceptionMessageToTheClient() {
        RuntimeException ex = new RuntimeException("npe at SomeInternalClass.java:42, contains a stack detail");

        ResponseEntity<ApiError> response = handler.handleUnexpected(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().code()).isEqualTo("INTERNAL_ERROR");
        assertThat(response.getBody().message()).isEqualTo("An unexpected error occurred.");
        assertThat(response.getBody().message()).doesNotContain("SomeInternalClass");
    }
}
