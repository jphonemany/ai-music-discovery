package com.aimusicdiscovery.backend.spotify;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import com.aimusicdiscovery.backend.config.SpotifyProperties;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyProfileResponse;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyTokenResponse;
import com.aimusicdiscovery.backend.web.error.ApiException;

import java.util.Base64;
import java.nio.charset.StandardCharsets;

/**
 * Talks to accounts.spotify.com (token exchange/refresh) and api.spotify.com
 * (profile fetch). This is the only class in the app that ever holds a raw
 * (unencrypted, in-memory only) Spotify access/refresh token; callers persist
 * results through TokenEncryptionService immediately.
 */
@Component
public class SpotifyAuthClient {

    private final RestClient accountsClient;
    private final RestClient apiClient;
    private final SpotifyProperties spotifyProperties;

    public SpotifyAuthClient(
        RestClient spotifyAccountsRestClient,
        RestClient spotifyApiRestClient,
        SpotifyProperties spotifyProperties
    ) {
        this.accountsClient = spotifyAccountsRestClient;
        this.apiClient = spotifyApiRestClient;
        this.spotifyProperties = spotifyProperties;
    }

    public SpotifyTokenResponse exchangeCodeForTokens(String code, String codeVerifier) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", spotifyProperties.redirectUri());
        form.add("client_id", spotifyProperties.clientId());
        form.add("code_verifier", codeVerifier);
        return postTokenRequest(form);
    }

    public SpotifyTokenResponse refreshAccessToken(String refreshToken) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", refreshToken);
        form.add("client_id", spotifyProperties.clientId());
        return postTokenRequest(form);
    }

    private SpotifyTokenResponse postTokenRequest(MultiValueMap<String, String> form) {
        try {
            return accountsClient.post()
                .uri("/api/token")
                .header(HttpHeaders.AUTHORIZATION, basicAuthHeader())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(SpotifyTokenResponse.class);
        } catch (Exception e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "SPOTIFY_UPSTREAM_ERROR",
                "Spotify token request failed: " + e.getMessage());
        }
    }

    public SpotifyProfileResponse fetchProfile(String accessToken) {
        try {
            return apiClient.get()
                .uri("/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .retrieve()
                .body(SpotifyProfileResponse.class);
        } catch (Exception e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "SPOTIFY_UPSTREAM_ERROR",
                "Failed to fetch Spotify profile: " + e.getMessage());
        }
    }

    /**
     * We hold a confidential client secret server-side, so the token exchange is
     * authenticated with it (Basic auth) in addition to sending the PKCE
     * code_verifier - both together, which Spotify supports and which is strictly
     * more defense-in-depth than PKCE alone. See docs/security-oauth.md.
     */
    private String basicAuthHeader() {
        String credentials = spotifyProperties.clientId() + ":" + spotifyProperties.clientSecret();
        return "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
    }
}
