package com.aimusicdiscovery.backend.controller;

import java.time.LocalDate;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.aimusicdiscovery.backend.dto.TasteComparisonDto;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.security.CurrentUserService;
import com.aimusicdiscovery.backend.service.TasteAnalysisService;

/**
 * FR-12 ("compare taste snapshots, playlists, and artists"). Only the taste-
 * snapshot comparison is built in Stage 12 - see roadmap.md's Stage 12 notes
 * for why playlist/artist comparison and the short-term-vs-long-term variant
 * are deliberately deferred rather than all four landing in one stage.
 */
@RestController
public class ComparisonController {

    private final CurrentUserService currentUserService;
    private final TasteAnalysisService tasteAnalysisService;

    public ComparisonController(CurrentUserService currentUserService, TasteAnalysisService tasteAnalysisService) {
        this.currentUserService = currentUserService;
        this.tasteAnalysisService = tasteAnalysisService;
    }

    @GetMapping("/api/comparisons/snapshots")
    public TasteComparisonDto compareSnapshots(
        @RequestParam LocalDate from,
        @RequestParam LocalDate to
    ) {
        User user = currentUserService.require();
        return tasteAnalysisService.compareSnapshots(user, from, to);
    }
}
