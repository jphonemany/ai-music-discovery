package com.aimusicdiscovery.backend.controller;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aimusicdiscovery.backend.dto.ArtistDto;
import com.aimusicdiscovery.backend.dto.RecentlyPlayedItemDto;
import com.aimusicdiscovery.backend.dto.TrackDto;
import com.aimusicdiscovery.backend.dto.UserSummaryDto;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.UserRepository;
import com.aimusicdiscovery.backend.security.CurrentUserService;
import com.aimusicdiscovery.backend.service.SpotifyIngestionService;
import com.aimusicdiscovery.backend.web.error.ApiException;

@RestController
public class UserController {

    private static final Set<String> VALID_TIME_RANGES = Set.of("short_term", "medium_term", "long_term");

    private final CurrentUserService currentUserService;
    private final SpotifyIngestionService ingestionService;
    private final UserRepository userRepository;

    public UserController(
        CurrentUserService currentUserService, SpotifyIngestionService ingestionService, UserRepository userRepository
    ) {
        this.currentUserService = currentUserService;
        this.ingestionService = ingestionService;
        this.userRepository = userRepository;
    }

    @GetMapping("/api/users/me")
    public UserSummaryDto me() {
        return UserSummaryDto.from(currentUserService.require());
    }

    /**
     * FR-14: deletes the account and all associated data. Every child table
     * referencing users(id) is ON DELETE CASCADE (see the V1-V7 migrations),
     * so deleting the User row is sufficient - listening events, playlists
     * (and their tracks/analysis), taste snapshots, recommendations, the
     * user's own recommendation_weights row, playlist previews, and
     * recommendation feedback all go with it. Shared catalog data (tracks,
     * artists, genres) is deliberately NOT touched - it isn't owned by this
     * user and other users' data may reference it.
     *
     * Does not and cannot revoke Spotify's own consent grant - the Spotify
     * Web API has no endpoint for an app to revoke its own access token (see
     * docs/security-oauth.md); the frontend surfaces a direct link to
     * Spotify's account-apps settings so the user can do that themselves.
     */
    @DeleteMapping("/api/users/me")
    public ResponseEntity<Void> deleteAccount(HttpServletRequest request) {
        User user = currentUserService.require();
        userRepository.delete(user);
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/users/me/top-artists")
    public List<ArtistDto> topArtists(@RequestParam(defaultValue = "medium_term") String range) {
        User user = currentUserService.require();
        return ingestionService.syncTopArtists(user, validateRange(range)).stream()
            .map(ArtistDto::from)
            .collect(Collectors.toList());
    }

    @GetMapping("/api/users/me/top-tracks")
    public List<TrackDto> topTracks(@RequestParam(defaultValue = "medium_term") String range) {
        User user = currentUserService.require();
        return ingestionService.syncTopTracks(user, validateRange(range)).stream()
            .map(TrackDto::from)
            .collect(Collectors.toList());
    }

    @GetMapping("/api/users/me/recently-played")
    public List<RecentlyPlayedItemDto> recentlyPlayed() {
        User user = currentUserService.require();
        return ingestionService.syncRecentlyPlayed(user).stream()
            .map(event -> new RecentlyPlayedItemDto(TrackDto.from(event.getTrack()), event.getPlayedAt()))
            .collect(Collectors.toList());
    }

    private String validateRange(String range) {
        if (!VALID_TIME_RANGES.contains(range)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "range must be one of " + VALID_TIME_RANGES);
        }
        return range;
    }
}
