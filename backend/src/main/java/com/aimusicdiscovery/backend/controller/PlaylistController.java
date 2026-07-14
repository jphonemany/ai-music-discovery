package com.aimusicdiscovery.backend.controller;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aimusicdiscovery.backend.dto.PlaylistDetailDto;
import com.aimusicdiscovery.backend.dto.PlaylistHealthReportDto;
import com.aimusicdiscovery.backend.dto.PlaylistSummaryDto;
import com.aimusicdiscovery.backend.dto.TrackDto;
import com.aimusicdiscovery.backend.entity.Playlist;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.PlaylistRepository;
import com.aimusicdiscovery.backend.repository.PlaylistTrackRepository;
import com.aimusicdiscovery.backend.security.CurrentUserService;
import com.aimusicdiscovery.backend.service.PlaylistAnalysisService;
import com.aimusicdiscovery.backend.service.SpotifyIngestionService;
import com.aimusicdiscovery.backend.web.error.ApiException;

@RestController
public class PlaylistController {

    private final CurrentUserService currentUserService;
    private final SpotifyIngestionService ingestionService;
    private final PlaylistRepository playlistRepository;
    private final PlaylistTrackRepository playlistTrackRepository;
    private final PlaylistAnalysisService playlistAnalysisService;

    public PlaylistController(
        CurrentUserService currentUserService,
        SpotifyIngestionService ingestionService,
        PlaylistRepository playlistRepository,
        PlaylistTrackRepository playlistTrackRepository,
        PlaylistAnalysisService playlistAnalysisService
    ) {
        this.currentUserService = currentUserService;
        this.ingestionService = ingestionService;
        this.playlistRepository = playlistRepository;
        this.playlistTrackRepository = playlistTrackRepository;
        this.playlistAnalysisService = playlistAnalysisService;
    }

    @GetMapping("/api/playlists")
    public List<PlaylistSummaryDto> playlists() {
        User user = currentUserService.require();
        return ingestionService.syncPlaylists(user).stream()
            .map(PlaylistSummaryDto::from)
            .collect(Collectors.toList());
    }

    /** Re-fetches tracks from Spotify only if the playlist's snapshot_id has changed since last sync. */
    @GetMapping("/api/playlists/{playlistId}")
    public PlaylistDetailDto playlistDetail(@PathVariable Long playlistId) {
        User user = currentUserService.require();
        Playlist playlist = playlistRepository.findById(playlistId)
            .filter(p -> p.getUser().getId().equals(user.getId()))
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Playlist not found."));

        boolean hasCachedTracks = !playlistTrackRepository.findByPlaylistOrderByIdPositionAsc(playlist).isEmpty();
        String snapshotBefore = playlist.getSnapshotId();

        Playlist updated = ingestionService.syncPlaylistMetadata(user, playlist);

        boolean snapshotChanged = !hasCachedTracks
            || snapshotBefore == null
            || !snapshotBefore.equals(updated.getSnapshotId());
        if (snapshotChanged) {
            ingestionService.syncPlaylistTracks(user, updated);
        }

        List<TrackDto> tracks = playlistTrackRepository.findByPlaylistOrderByIdPositionAsc(updated).stream()
            .map(pt -> TrackDto.from(pt.getTrack()))
            .collect(Collectors.toList());
        return new PlaylistDetailDto(PlaylistSummaryDto.from(updated), tracks);
    }

    /** Returns (or serves cached) health analysis, keyed by the playlist's current snapshot_id (api-contract.md §6, FR-9). */
    @PostMapping("/api/playlists/{playlistId}/analyze")
    public PlaylistHealthReportDto analyzePlaylist(@PathVariable Long playlistId) {
        User user = currentUserService.require();
        return playlistAnalysisService.analyze(user, playlistId);
    }
}
