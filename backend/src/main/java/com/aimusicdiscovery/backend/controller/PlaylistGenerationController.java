package com.aimusicdiscovery.backend.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.aimusicdiscovery.backend.dto.PlaylistGenerateRequestDto;
import com.aimusicdiscovery.backend.dto.PlaylistPreviewDto;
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
    public PlaylistPreviewDto generate(@RequestBody PlaylistGenerateRequestDto request) {
        User user = currentUserService.require();
        return playlistGenerationService.generatePreview(user, request.prompt(), request.controls());
    }
}
