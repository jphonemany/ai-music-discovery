package com.aimusicdiscovery.backend.controller;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aimusicdiscovery.backend.dto.ArtistDto;
import com.aimusicdiscovery.backend.dto.RecentlyPlayedItemDto;
import com.aimusicdiscovery.backend.dto.TrackDto;
import com.aimusicdiscovery.backend.dto.UserSummaryDto;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.security.CurrentUserService;
import com.aimusicdiscovery.backend.service.SpotifyIngestionService;
import com.aimusicdiscovery.backend.web.error.ApiException;

@RestController
public class UserController {

    private static final Set<String> VALID_TIME_RANGES = Set.of("short_term", "medium_term", "long_term");

    private final CurrentUserService currentUserService;
    private final SpotifyIngestionService ingestionService;

    public UserController(CurrentUserService currentUserService, SpotifyIngestionService ingestionService) {
        this.currentUserService = currentUserService;
        this.ingestionService = ingestionService;
    }

    @GetMapping("/api/users/me")
    public UserSummaryDto me() {
        return UserSummaryDto.from(currentUserService.require());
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
