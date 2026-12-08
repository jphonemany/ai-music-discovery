package com.aimusicdiscovery.backend.controller;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.aimusicdiscovery.backend.config.SecurityConfig;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.UserRepository;
import com.aimusicdiscovery.backend.service.SpotifyOAuthService;
import com.aimusicdiscovery.backend.service.SpotifyOAuthService.AuthorizationStart;
import com.aimusicdiscovery.backend.web.error.ApiException;

@WebMvcTest(controllers = AuthController.class)
@org.springframework.context.annotation.Import(SecurityConfig.class)
@TestPropertySource(properties = {
    "app.frontend-url=http://127.0.0.1:5173",
    "app.cors.allowed-origins=http://127.0.0.1:5173"
})
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private SpotifyOAuthService spotifyOAuthService;

    @MockBean
    private UserRepository userRepository;

    @Test
    void login_redirectsToSpotifyAuthorizeUrlAndPinsStateToThisBrowser() throws Exception {
        when(spotifyOAuthService.startAuthorization()).thenReturn(new AuthorizationStart(
            "https://accounts.spotify.com/authorize?client_id=abc&state=xyz", "xyz"));

        mockMvc.perform(get("/api/auth/spotify/login"))
            .andExpect(status().isFound())
            .andExpect(header().string("Location", "https://accounts.spotify.com/authorize?client_id=abc&state=xyz"))
            .andExpect(header().string("Set-Cookie", allOf(
                containsString("oauth_state=xyz"), containsString("HttpOnly"),
                containsString("SameSite=Lax"), containsString("Path=/api/auth/spotify"))));
    }

    @Test
    void callback_withoutStateCookie_isRejectedWithoutCallingService() throws Exception {
        // An attacker's finished callback link, opened in the victim's browser (login CSRF).
        mockMvc.perform(get("/api/auth/spotify/callback")
                .param("code", "attacker-code")
                .param("state", "attacker-state"))
            .andExpect(status().isFound())
            .andExpect(header().string("Location", "http://127.0.0.1:5173/login?authError=oauth_state_invalid"));

        verify(spotifyOAuthService, never()).handleCallback(anyString(), anyString());
    }

    @Test
    void callback_withStateCookieFromADifferentLogin_isRejectedWithoutCallingService() throws Exception {
        mockMvc.perform(get("/api/auth/spotify/callback")
                .param("code", "attacker-code")
                .param("state", "attacker-state")
                .cookie(new Cookie("oauth_state", "victims-own-state")))
            .andExpect(status().isFound())
            .andExpect(header().string("Location", "http://127.0.0.1:5173/login?authError=oauth_state_invalid"));

        verify(spotifyOAuthService, never()).handleCallback(anyString(), anyString());
    }

    @Test
    void callback_withUnexpectedErrorValue_doesNotReflectIt() throws Exception {
        mockMvc.perform(get("/api/auth/spotify/callback").param("error", "x&next=https://evil.example"))
            .andExpect(status().isFound())
            .andExpect(header().string("Location", "http://127.0.0.1:5173/login?authError=spotify_error"));
    }

    @Test
    void callback_withSpotifyError_redirectsToFrontendLoginWithoutCallingService() throws Exception {
        mockMvc.perform(get("/api/auth/spotify/callback").param("error", "access_denied"))
            .andExpect(status().isFound())
            .andExpect(header().string("Location", "http://127.0.0.1:5173/login?authError=access_denied"));

        verify(spotifyOAuthService, never()).handleCallback(anyString(), anyString());
    }

    @Test
    void callback_withValidCodeAndState_establishesSessionAndRedirectsHome() throws Exception {
        User user = new User("spotify-user-1");
        user.setId(5L);
        when(spotifyOAuthService.handleCallback("good-code", "good-state")).thenReturn(user);

        mockMvc.perform(get("/api/auth/spotify/callback")
                .param("code", "good-code")
                .param("state", "good-state")
                .cookie(new Cookie("oauth_state", "good-state")))
            .andExpect(status().isFound())
            .andExpect(header().string("Location", "http://127.0.0.1:5173/"));
    }

    @Test
    void callback_withInvalidState_redirectsToFrontendWithAuthErrorInsteadOfThrowing() throws Exception {
        when(spotifyOAuthService.handleCallback(eq("some-code"), eq("bad-state")))
            .thenThrow(new ApiException(HttpStatus.BAD_REQUEST, "OAUTH_STATE_INVALID", "invalid state"));

        mockMvc.perform(get("/api/auth/spotify/callback")
                .param("code", "some-code")
                .param("state", "bad-state")
                .cookie(new Cookie("oauth_state", "bad-state")))
            .andExpect(status().isFound())
            .andExpect(header().string("Location", "http://127.0.0.1:5173/login?authError=oauth_state_invalid"));
    }

    @Test
    void status_whenNotAuthenticated_returnsAuthenticatedFalse() throws Exception {
        mockMvc.perform(get("/api/auth/status"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.authenticated").value(false))
            .andExpect(jsonPath("$.user").doesNotExist());
    }

    @Test
    void status_whenAuthenticated_returnsUserSummary() throws Exception {
        User user = new User("spotify-user-9");
        user.setId(9L);
        user.setDisplayName("Test User");
        when(userRepository.findById(9L)).thenReturn(Optional.of(user));

        Authentication auth = new UsernamePasswordAuthenticationToken(
            9L, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

        mockMvc.perform(get("/api/auth/status").with(authentication(auth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.authenticated").value(true))
            .andExpect(jsonPath("$.user.displayName").value("Test User"));
    }

    @Test
    void logout_returnsNoContent() throws Exception {
        mockMvc.perform(post("/api/auth/logout"))
            .andExpect(status().isNoContent());
    }
}
