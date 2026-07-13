package com.aimusicdiscovery.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.util.UriComponentsBuilder;

import com.aimusicdiscovery.backend.config.SpotifyProperties;
import com.aimusicdiscovery.backend.entity.SpotifyToken;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.SpotifyTokenRepository;
import com.aimusicdiscovery.backend.repository.UserRepository;
import com.aimusicdiscovery.backend.security.OAuthStateStore;
import com.aimusicdiscovery.backend.security.PkceUtil;
import com.aimusicdiscovery.backend.security.TokenEncryptionService;
import com.aimusicdiscovery.backend.spotify.SpotifyAuthClient;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyProfileResponse;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyTokenResponse;
import com.aimusicdiscovery.backend.web.error.ApiException;

class SpotifyOAuthServiceTest {

    private SpotifyAuthClient spotifyAuthClient;
    private UserRepository userRepository;
    private SpotifyTokenRepository spotifyTokenRepository;
    private OAuthStateStore stateStore;
    private SpotifyOAuthService service;

    @BeforeEach
    void setUp() {
        spotifyAuthClient = mock(SpotifyAuthClient.class);
        userRepository = mock(UserRepository.class);
        spotifyTokenRepository = mock(SpotifyTokenRepository.class);
        stateStore = new OAuthStateStore();

        SpotifyProperties properties = new SpotifyProperties(
            "test-client-id", "test-client-secret",
            "http://127.0.0.1:8080/api/auth/spotify/callback",
            List.of("user-read-private", "user-top-read"));

        byte[] keyBytes = new byte[32];
        new SecureRandom().nextBytes(keyBytes);
        TokenEncryptionService tokenEncryptionService =
            new TokenEncryptionService(Base64.getEncoder().encodeToString(keyBytes));

        service = new SpotifyOAuthService(
            properties, stateStore, spotifyAuthClient, tokenEncryptionService, userRepository, spotifyTokenRepository);
    }

    @Test
    void buildAuthorizeUrl_isAWellFormedUriWithPkceChallengeAndState() {
        String url = service.buildAuthorizeUrl();

        // The space-separated scope list (and any other reserved characters)
        // must be percent-encoded, or java.net.URI.create() throws
        // IllegalArgumentException at request time - AuthController does exactly
        // that when building the redirect, so this must not throw.
        URI uri = URI.create(url);

        var params = UriComponentsBuilder.fromUri(uri).build().getQueryParams();
        assertThat(params.getFirst("client_id")).isEqualTo("test-client-id");
        assertThat(params.getFirst("code_challenge_method")).isEqualTo("S256");
        assertThat(params.getFirst("redirect_uri")).isEqualTo("http://127.0.0.1:8080/api/auth/spotify/callback");
        assertThat(URLDecoder.decode(params.getFirst("scope"), StandardCharsets.UTF_8))
            .isEqualTo("user-read-private user-top-read");
        assertThat(params.getFirst("state")).isNotBlank();
        assertThat(params.getFirst("code_challenge")).isNotBlank();
    }

    @Test
    void handleCallback_withValidState_createsNewUserAndPersistsEncryptedTokens() {
        String state = registerFreshState();
        stubSuccessfulTokenExchangeAndProfile("spotify-user-1", "new.user@example.com");
        when(userRepository.findBySpotifyUserId("spotify-user-1")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(42L);
            return u;
        });
        when(spotifyTokenRepository.findByUser(any())).thenReturn(Optional.empty());

        User result = service.handleCallback("auth-code-abc", state);

        assertThat(result.getSpotifyUserId()).isEqualTo("spotify-user-1");
        assertThat(result.getEmail()).isEqualTo("new.user@example.com");
        verify(spotifyTokenRepository, times(1)).save(any(SpotifyToken.class));
    }

    @Test
    void handleCallback_withExistingUser_updatesRatherThanDuplicates() {
        String state = registerFreshState();
        stubSuccessfulTokenExchangeAndProfile("spotify-user-2", "updated@example.com");
        User existing = new User("spotify-user-2");
        existing.setId(7L);
        when(userRepository.findBySpotifyUserId("spotify-user-2")).thenReturn(Optional.of(existing));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(spotifyTokenRepository.findByUser(existing)).thenReturn(Optional.empty());

        User result = service.handleCallback("auth-code-xyz", state);

        assertThat(result.getId()).isEqualTo(7L);
        assertThat(result.getEmail()).isEqualTo("updated@example.com");
        verify(userRepository, times(1)).save(any(User.class));
    }

    @Test
    void handleCallback_withUnknownState_throwsOAuthStateInvalid() {
        assertThatThrownBy(() -> service.handleCallback("some-code", "state-that-was-never-issued"))
            .isInstanceOf(ApiException.class)
            .hasMessageContaining("state");
    }

    @Test
    void handleCallback_withReplayedState_secondAttemptFails() {
        // Duplicate-OAuth-callback protection, exercised through the service
        // (not just OAuthStateStore directly): a real state, consumed once via a
        // full handleCallback, cannot be reused by a second callback.
        String state = registerFreshState();
        stubSuccessfulTokenExchangeAndProfile("spotify-user-3", "user3@example.com");
        when(userRepository.findBySpotifyUserId("spotify-user-3")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(99L);
            return u;
        });
        when(spotifyTokenRepository.findByUser(any())).thenReturn(Optional.empty());

        service.handleCallback("auth-code-1", state);

        assertThatThrownBy(() -> service.handleCallback("auth-code-1-replayed", state))
            .isInstanceOf(ApiException.class)
            .hasMessageContaining("state");
    }

    private String registerFreshState() {
        String verifier = PkceUtil.generateCodeVerifier();
        String state = PkceUtil.generateState();
        stateStore.put(state, verifier);
        return state;
    }

    private void stubSuccessfulTokenExchangeAndProfile(String spotifyUserId, String email) {
        when(spotifyAuthClient.exchangeCodeForTokens(anyString(), anyString()))
            .thenReturn(new SpotifyTokenResponse("access-token-value", "Bearer", "user-read-private", 3600L,
                "refresh-token-value"));
        when(spotifyAuthClient.fetchProfile(eq("access-token-value")))
            .thenReturn(new SpotifyProfileResponse(spotifyUserId, "Test User", email, List.of()));
    }
}
