package com.aimusicdiscovery.backend.service;

import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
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

/**
 * Orchestrates the Authorization Code + PKCE flow end to end: building the
 * authorize URL, validating the callback (state + PKCE), exchanging the code,
 * and persisting the user + encrypted tokens.
 */
@Service
public class SpotifyOAuthService {

    private static final Logger log = LoggerFactory.getLogger(SpotifyOAuthService.class);

    private final SpotifyProperties spotifyProperties;
    private final OAuthStateStore stateStore;
    private final SpotifyAuthClient spotifyAuthClient;
    private final TokenEncryptionService tokenEncryptionService;
    private final UserRepository userRepository;
    private final SpotifyTokenRepository spotifyTokenRepository;

    public SpotifyOAuthService(
        SpotifyProperties spotifyProperties,
        OAuthStateStore stateStore,
        SpotifyAuthClient spotifyAuthClient,
        TokenEncryptionService tokenEncryptionService,
        UserRepository userRepository,
        SpotifyTokenRepository spotifyTokenRepository
    ) {
        this.spotifyProperties = spotifyProperties;
        this.stateStore = stateStore;
        this.spotifyAuthClient = spotifyAuthClient;
        this.tokenEncryptionService = tokenEncryptionService;
        this.userRepository = userRepository;
        this.spotifyTokenRepository = spotifyTokenRepository;
    }

    public String buildAuthorizeUrl() {
        String codeVerifier = PkceUtil.generateCodeVerifier();
        String codeChallenge = PkceUtil.deriveCodeChallenge(codeVerifier);
        String state = PkceUtil.generateState();
        stateStore.put(state, codeVerifier);

        return UriComponentsBuilder.fromHttpUrl("https://accounts.spotify.com/authorize")
            .queryParam("client_id", spotifyProperties.clientId())
            .queryParam("response_type", "code")
            .queryParam("redirect_uri", spotifyProperties.redirectUri())
            .queryParam("code_challenge_method", "S256")
            .queryParam("code_challenge", codeChallenge)
            .queryParam("state", state)
            .queryParam("scope", String.join(" ", scopesOrDefault()))
            .encode()
            .build()
            .toUriString();
    }

    /**
     * Validates state (rejecting missing/expired/replayed values - state is
     * single-use, see OAuthStateStore), exchanges the code, fetches the profile,
     * and upserts the local user + encrypted tokens. Returns the persisted user.
     */
    public User handleCallback(String code, String state) {
        if (state == null || state.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "OAUTH_STATE_INVALID", "Missing state parameter.");
        }
        String codeVerifier = stateStore.consume(state);
        if (codeVerifier == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "OAUTH_STATE_INVALID",
                "OAuth state is invalid, expired, or has already been used.");
        }

        SpotifyTokenResponse tokenResponse = spotifyAuthClient.exchangeCodeForTokens(code, codeVerifier);
        log.info("Spotify granted scopes: {}", tokenResponse.scope());
        SpotifyProfileResponse profile = spotifyAuthClient.fetchProfile(tokenResponse.accessToken());

        User user = userRepository.findBySpotifyUserId(profile.id())
            .orElseGet(() -> new User(profile.id()));
        user.setDisplayName(profile.displayName());
        user.setEmail(profile.email());
        user.setImageUrl(profile.primaryImageUrl());
        user.touch();
        user = userRepository.save(user);

        persistTokens(user, tokenResponse);
        return user;
    }

    private void persistTokens(User user, SpotifyTokenResponse tokenResponse) {
        String encryptedAccessToken = tokenEncryptionService.encrypt(tokenResponse.accessToken());
        String encryptedRefreshToken = tokenEncryptionService.encrypt(tokenResponse.refreshToken());
        Instant expiresAt = Instant.now().plusSeconds(tokenResponse.expiresInSeconds());

        SpotifyToken existing = spotifyTokenRepository.findByUser(user).orElse(null);
        if (existing == null) {
            spotifyTokenRepository.save(
                new SpotifyToken(user, encryptedAccessToken, encryptedRefreshToken, expiresAt));
        } else {
            existing.update(encryptedAccessToken, encryptedRefreshToken, expiresAt);
            spotifyTokenRepository.save(existing);
        }
    }

    private List<String> scopesOrDefault() {
        return spotifyProperties.scopes() == null || spotifyProperties.scopes().isEmpty()
            ? List.of("user-read-private")
            : spotifyProperties.scopes();
    }
}
