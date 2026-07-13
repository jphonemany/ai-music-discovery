package com.aimusicdiscovery.backend.controller;

import java.util.List;
import java.util.stream.Collectors;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aimusicdiscovery.backend.dto.GenreWeightDto;
import com.aimusicdiscovery.backend.dto.TasteProfileDto;
import com.aimusicdiscovery.backend.dto.TasteSnapshotDto;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.security.CurrentUserService;
import com.aimusicdiscovery.backend.service.TasteAnalysisService;
import com.aimusicdiscovery.backend.service.TasteProfile;

@RestController
public class TasteController {

    private final CurrentUserService currentUserService;
    private final TasteAnalysisService tasteAnalysisService;

    public TasteController(CurrentUserService currentUserService, TasteAnalysisService tasteAnalysisService) {
        this.currentUserService = currentUserService;
        this.tasteAnalysisService = tasteAnalysisService;
    }

    @GetMapping("/api/taste/profile")
    public TasteProfileDto profile() {
        User user = currentUserService.require();
        return TasteProfileDto.from(tasteAnalysisService.getProfile(user));
    }

    @GetMapping("/api/taste/genres")
    public List<GenreWeightDto> genres() {
        User user = currentUserService.require();
        TasteProfile profile = tasteAnalysisService.getProfile(user);
        return profile.genreDistribution().stream().map(GenreWeightDto::from).collect(Collectors.toList());
    }

    @GetMapping("/api/taste/history")
    public List<TasteSnapshotDto> history() {
        User user = currentUserService.require();
        return tasteAnalysisService.getHistory(user).stream().map(TasteSnapshotDto::from).collect(Collectors.toList());
    }

    @PostMapping("/api/taste/snapshots")
    public TasteProfileDto forceSnapshot() {
        User user = currentUserService.require();
        return TasteProfileDto.from(tasteAnalysisService.forceSnapshot(user));
    }
}
