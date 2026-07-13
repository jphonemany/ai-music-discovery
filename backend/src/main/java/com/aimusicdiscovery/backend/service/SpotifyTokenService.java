package com.aimusicdiscovery.backend.service;

import java.time.Duration;
import java.time.Instant;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.aimusicdiscovery.backend.entity.SpotifyToken;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.SpotifyTokenRepository;
import com.aimusicdiscovery.backend.security.TokenEncryptionService;
import com.aimusicdiscovery.backend.spotify.SpotifyAuthClient;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyTokenResponse;
import com.aimusicdiscovery.backend.web.error.ApiException;

/**
 * Returns a valid (non-expired) Spotify access token for a user, transparently
 * refreshing it first if it's expired or about to expire. Callers (Stage 4+
 * Spotify data ingestion) never see encrypted-at-rest tokens or expiry logic.
 */
@Service
public class SpotifyTokenService {

    /** Refresh a little before actual expiry to avoid racing a request against it. */
    private static final Duration REFRESH_BUFFER = Duration.ofSeconds(60);

    private final SpotifyTokenRepository spotifyTokenRepository;
    private final SpotifyAuthClient spotifyAuthClient;
    private final TokenEncryptionService tokenEncryptionService;

    public SpotifyTokenService(
        SpotifyTokenRepository spotifyTokenRepository,
        SpotifyAuthClient spotifyAuthClient,
        TokenEncryptionService tokenEncryptionService
    ) {
        this.spotifyTokenRepository = spotifyTokenRepository;
        this.spotifyAuthClient = spotifyAuthClient;
        this.tokenEncryptionService = tokenEncryptionService;
    }

    public String getValidAccessToken(User user) {
        SpotifyToken token = spotifyTokenRepository.findByUser(user)
            .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "SPOTIFY_TOKEN_EXPIRED",
                "No Spotify token on file for this user; please log in again."));

        if (Instant.now().plus(REFRESH_BUFFER).isBefore(token.getExpiresAt())) {
            return tokenEncryptionService.decrypt(token.getEncryptedAccessToken());
        }

        String refreshToken = tokenEncryptionService.decrypt(token.getEncryptedRefreshToken());
        SpotifyTokenResponse refreshed = spotifyAuthClient.refreshAccessToken(refreshToken);

        String newEncryptedAccessToken = tokenEncryptionService.encrypt(refreshed.accessToken());
        // Spotify may or may not rotate the refresh token on refresh; keep the old
        // one encrypted-at-rest if a new one wasn't issued.
        String newEncryptedRefreshToken = refreshed.refreshToken() != null
            ? tokenEncryptionService.encrypt(refreshed.refreshToken())
            : token.getEncryptedRefreshToken();
        Instant newExpiresAt = Instant.now().plusSeconds(refreshed.expiresInSeconds());

        token.update(newEncryptedAccessToken, newEncryptedRefreshToken, newExpiresAt);
        spotifyTokenRepository.save(token);

        return refreshed.accessToken();
    }
}
