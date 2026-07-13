package com.aimusicdiscovery.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.aimusicdiscovery.backend.entity.SpotifyToken;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.SpotifyTokenRepository;
import com.aimusicdiscovery.backend.security.TokenEncryptionService;
import com.aimusicdiscovery.backend.spotify.SpotifyAuthClient;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyTokenResponse;

class SpotifyTokenServiceTest {

    private SpotifyTokenRepository spotifyTokenRepository;
    private SpotifyAuthClient spotifyAuthClient;
    private TokenEncryptionService tokenEncryptionService;
    private SpotifyTokenService service;
    private User user;

    @BeforeEach
    void setUp() {
        spotifyTokenRepository = mock(SpotifyTokenRepository.class);
        spotifyAuthClient = mock(SpotifyAuthClient.class);

        byte[] keyBytes = new byte[32];
        new SecureRandom().nextBytes(keyBytes);
        tokenEncryptionService = new TokenEncryptionService(Base64.getEncoder().encodeToString(keyBytes));

        service = new SpotifyTokenService(spotifyTokenRepository, spotifyAuthClient, tokenEncryptionService);
        user = new User("spotify-user-1");
        user.setId(1L);
    }

    @Test
    void getValidAccessToken_whenNotExpired_returnsDecryptedTokenWithoutRefreshing() {
        SpotifyToken token = new SpotifyToken(
            user,
            tokenEncryptionService.encrypt("still-valid-access-token"),
            tokenEncryptionService.encrypt("refresh-token"),
            Instant.now().plusSeconds(3600));
        when(spotifyTokenRepository.findByUser(user)).thenReturn(Optional.of(token));

        String result = service.getValidAccessToken(user);

        assertThat(result).isEqualTo("still-valid-access-token");
        verify(spotifyAuthClient, never()).refreshAccessToken(anyString());
    }

    @Test
    void getValidAccessToken_whenExpired_refreshesAndPersistsNewToken() {
        SpotifyToken token = new SpotifyToken(
            user,
            tokenEncryptionService.encrypt("expired-access-token"),
            tokenEncryptionService.encrypt("original-refresh-token"),
            Instant.now().minusSeconds(10));
        when(spotifyTokenRepository.findByUser(user)).thenReturn(Optional.of(token));
        when(spotifyAuthClient.refreshAccessToken("original-refresh-token"))
            .thenReturn(new SpotifyTokenResponse("new-access-token", "Bearer", "user-read-private", 3600L, null));

        String result = service.getValidAccessToken(user);

        assertThat(result).isEqualTo("new-access-token");
        assertThat(tokenEncryptionService.decrypt(token.getEncryptedAccessToken())).isEqualTo("new-access-token");
        // No rotated refresh token in the response: original must be preserved.
        assertThat(tokenEncryptionService.decrypt(token.getEncryptedRefreshToken())).isEqualTo("original-refresh-token");
        verify(spotifyTokenRepository).save(token);
    }

    @Test
    void getValidAccessToken_whenSpotifyRotatesRefreshToken_persistsTheNewOne() {
        SpotifyToken token = new SpotifyToken(
            user,
            tokenEncryptionService.encrypt("expired-access-token"),
            tokenEncryptionService.encrypt("original-refresh-token"),
            Instant.now().minusSeconds(10));
        when(spotifyTokenRepository.findByUser(user)).thenReturn(Optional.of(token));
        when(spotifyAuthClient.refreshAccessToken("original-refresh-token"))
            .thenReturn(new SpotifyTokenResponse("new-access-token", "Bearer", "user-read-private", 3600L,
                "rotated-refresh-token"));

        service.getValidAccessToken(user);

        assertThat(tokenEncryptionService.decrypt(token.getEncryptedRefreshToken())).isEqualTo("rotated-refresh-token");
    }

    @Test
    void getValidAccessToken_refreshesWhenWithinBufferOfExpiry() {
        // 30s left is inside the 60s refresh buffer - must proactively refresh,
        // not wait until actually expired.
        SpotifyToken token = new SpotifyToken(
            user,
            tokenEncryptionService.encrypt("soon-to-expire-token"),
            tokenEncryptionService.encrypt("refresh-token"),
            Instant.now().plusSeconds(30));
        when(spotifyTokenRepository.findByUser(user)).thenReturn(Optional.of(token));
        when(spotifyAuthClient.refreshAccessToken(anyString()))
            .thenReturn(new SpotifyTokenResponse("refreshed-token", "Bearer", "user-read-private", 3600L, null));

        String result = service.getValidAccessToken(user);

        assertThat(result).isEqualTo("refreshed-token");
        verify(spotifyAuthClient).refreshAccessToken(anyString());
    }
}
