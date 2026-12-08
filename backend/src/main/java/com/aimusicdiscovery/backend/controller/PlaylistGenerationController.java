package com.aimusicdiscovery.backend.controller;

import jakarta.validation.Valid;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.aimusicdiscovery.backend.dto.PlaylistGenerateRequestDto;
import com.aimusicdiscovery.backend.dto.PlaylistPreviewDto;
import com.aimusicdiscovery.backend.dto.PlaylistSummaryDto;
import com.aimusicdiscovery.backend.dto.RegenerateTrackRequestDto;
import com.aimusicdiscovery.backend.dto.SaveToSpotifyRequestDto;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.security.CurrentUserService;
import com.aimusicdiscovery.backend.service.PlaylistGenerationService;

@RestController
public class PlaylistGenerationController {

    private final CurrentUserService currentUserService;
    private final PlaylistGenerationService playlistGenerationService;

    public PlaylistGenerationController(
        CurrentUserService currentUserService,
        PlaylistGenerationService playlistGenerationService
    ) {
        this.currentUserService = currentUserService;
        this.playlistGenerationService = playlistGenerationService;
    }

    @PostMapping("/api/playlists/generate")
    public PlaylistPreviewDto generate(@Valid @RequestBody PlaylistGenerateRequestDto request) {
        User user = currentUserService.require();
        return playlistGenerationService.generatePreview(user, request.prompt(), request.controls());
    }

    @PostMapping("/api/playlists/{previewId}/regenerate-track")
    public PlaylistPreviewDto regenerateTrack(
        @PathVariable Long previewId, @RequestBody RegenerateTrackRequestDto request
    ) {
        User user = currentUserService.require();
        return playlistGenerationService.regenerateTrack(user, previewId, request.position());
    }

    @PostMapping("/api/playlists/save-to-spotify")
    public PlaylistSummaryDto saveToSpotify(@Valid @RequestBody SaveToSpotifyRequestDto request) {
        User user = currentUserService.require();
        return playlistGenerationService.saveToSpotify(user, request.previewId());
    }
}
