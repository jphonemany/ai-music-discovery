package com.aimusicdiscovery.backend.controller;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aimusicdiscovery.backend.dto.AuthStatusResponse;
import com.aimusicdiscovery.backend.dto.UserSummaryDto;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.UserRepository;
import com.aimusicdiscovery.backend.security.SecurityUtils;
import com.aimusicdiscovery.backend.service.SpotifyOAuthService;
import com.aimusicdiscovery.backend.service.SpotifyOAuthService.AuthorizationStart;
import com.aimusicdiscovery.backend.web.error.ApiException;

import java.util.List;

@RestController
public class AuthController {

    /**
     * Holds the OAuth state on the browser that started the login. Without it the
     * state only lives on the server, so an attacker could start a login with their
     * own Spotify account and send the finished callback link to someone else, who
     * would then be signed in as the attacker (login CSRF). Scoped to the auth
     * endpoints, HttpOnly, and short-lived.
     */
    static final String STATE_COOKIE = "oauth_state";
    private static final String STATE_COOKIE_PATH = "/api/auth/spotify";
    private static final Duration STATE_COOKIE_TTL = Duration.ofMinutes(10);

    private final SpotifyOAuthService spotifyOAuthService;
    private final SecurityContextRepository securityContextRepository;
    private final UserRepository userRepository;
    private final String frontendUrl;
    private final boolean secureCookies;

    public AuthController(
        SpotifyOAuthService spotifyOAuthService,
        SecurityContextRepository securityContextRepository,
        UserRepository userRepository,
        @Value("${app.frontend-url}") String frontendUrl,
        @Value("${server.servlet.session.cookie.secure:false}") boolean secureCookies
    ) {
        this.spotifyOAuthService = spotifyOAuthService;
        this.securityContextRepository = securityContextRepository;
        this.userRepository = userRepository;
        this.frontendUrl = frontendUrl;
        this.secureCookies = secureCookies;
    }

    @GetMapping("/api/auth/spotify/login")
    public ResponseEntity<Void> login() {
        AuthorizationStart start = spotifyOAuthService.startAuthorization();
        return ResponseEntity.status(302)
            .header(HttpHeaders.SET_COOKIE, stateCookie(start.state(), STATE_COOKIE_TTL).toString())
            .location(URI.create(start.authorizeUrl()))
            .build();
    }

    /**
     * Browser-navigated redirect target, not a JSON API call - failures redirect
     * back to the frontend with an ?authError= query param instead of returning
     * a raw error body, since there's no SPA code running here to read JSON yet.
     */
    @GetMapping("/api/auth/spotify/callback")
    public ResponseEntity<Void> callback(
        @RequestParam(required = false) String code,
        @RequestParam(required = false) String state,
        @RequestParam(required = false) String error,
        @CookieValue(name = STATE_COOKIE, required = false) String stateFromCookie,
        HttpServletRequest request,
        HttpServletResponse response
    ) {
        // The state cookie is single-use: clear it whatever happens next.
        response.addHeader(HttpHeaders.SET_COOKIE, stateCookie("", Duration.ZERO).toString());
        if (error != null) {
            // Only pass on a known value - never reflect Spotify's raw query param.
            return redirectToFrontend("/login?authError=" + ("access_denied".equals(error) ? "access_denied" : "spotify_error"));
        }
        if (!sameValue(state, stateFromCookie)) {
            return redirectToFrontend("/login?authError=oauth_state_invalid");
        }
        try {
            User user = spotifyOAuthService.handleCallback(code, state);
            establishSession(user, request, response);
            return redirectToFrontend("/");
        } catch (ApiException e) {
            return redirectToFrontend("/login?authError=" + e.getCode().toLowerCase());
        }
    }

    @PostMapping("/api/auth/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        // Ends our session only. Does not revoke Spotify's own consent grant -
        // the user must do that from their Spotify account settings; see
        // docs/security-oauth.md.
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/auth/status")
    public ResponseEntity<AuthStatusResponse> status() {
        Long userId = SecurityUtils.currentUserId();
        if (userId == null) {
            return ResponseEntity.ok(AuthStatusResponse.anonymous());
        }
        return userRepository.findById(userId)
            .map(u -> ResponseEntity.ok(AuthStatusResponse.of(UserSummaryDto.from(u))))
            .orElseGet(() -> ResponseEntity.ok(AuthStatusResponse.anonymous()));
    }

    private void establishSession(User user, HttpServletRequest request, HttpServletResponse response) {
        var authorities = List.of(new SimpleGrantedAuthority("ROLE_USER"));
        var authentication = new UsernamePasswordAuthenticationToken(user.getId(), null, authorities);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        // New session id on login, so a session id planted before login (session
        // fixation) can't be reused afterwards.
        if (request.getSession(false) != null) {
            request.changeSessionId();
        } else {
            request.getSession(true);
        }
        securityContextRepository.saveContext(context, request, response);
    }

    private ResponseCookie stateCookie(String value, Duration maxAge) {
        return ResponseCookie.from(STATE_COOKIE, value)
            .httpOnly(true)
            .secure(secureCookies)
            .sameSite("Lax") // still sent on Spotify's top-level redirect back to the callback
            .path(STATE_COOKIE_PATH)
            .maxAge(maxAge)
            .build();
    }

    private static boolean sameValue(String a, String b) {
        if (a == null || b == null || a.isBlank() || b.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private ResponseEntity<Void> redirectToFrontend(String path) {
        return ResponseEntity.status(302).location(URI.create(frontendUrl + path)).build();
    }
}
