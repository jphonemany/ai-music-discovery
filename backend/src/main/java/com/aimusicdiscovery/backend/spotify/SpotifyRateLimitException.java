package com.aimusicdiscovery.backend.spotify;

/** Internal signal carrying Spotify's Retry-After value; always translated to an ApiException before leaving the client. */
class SpotifyRateLimitException extends RuntimeException {
    private final long retryAfterSeconds;

    SpotifyRateLimitException(long retryAfterSeconds) {
        super("Spotify rate limit hit, retry after " + retryAfterSeconds + "s");
        this.retryAfterSeconds = retryAfterSeconds;
    }

    long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
