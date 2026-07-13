package com.aimusicdiscovery.backend.controller;

import java.net.URI;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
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
import com.aimusicdiscovery.backend.web.error.ApiException;

import java.util.List;

@RestController
public class AuthController {

    private final SpotifyOAuthService spotifyOAuthService;
    private final SecurityContextRepository securityContextRepository;
    private final UserRepository userRepository;
    private final String frontendUrl;

    public AuthController(
        SpotifyOAuthService spotifyOAuthService,
        SecurityContextRepository securityContextRepository,
        UserRepository userRepository,
        @Value("${app.frontend-url}") String frontendUrl
    ) {
        this.spotifyOAuthService = spotifyOAuthService;
        this.securityContextRepository = securityContextRepository;
        this.userRepository = userRepository;
        this.frontendUrl = frontendUrl;
    }

    @GetMapping("/api/auth/spotify/login")
    public ResponseEntity<Void> login() {
        String authorizeUrl = spotifyOAuthService.buildAuthorizeUrl();
        return ResponseEntity.status(302).location(URI.create(authorizeUrl)).build();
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
        HttpServletRequest request,
        HttpServletResponse response
    ) {
        if (error != null) {
            return redirectToFrontend("/login?authError=" + error);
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
        request.getSession(true);
        securityContextRepository.saveContext(context, request, response);
    }

    private ResponseEntity<Void> redirectToFrontend(String path) {
        return ResponseEntity.status(302).location(URI.create(frontendUrl + path)).build();
    }
}
