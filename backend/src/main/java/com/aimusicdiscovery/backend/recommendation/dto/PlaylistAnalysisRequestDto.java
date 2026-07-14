package com.aimusicdiscovery.backend.recommendation.dto;

import java.util.List;

/** Mirrors app/playlist_analysis.py's PlaylistAnalysisRequest exactly (snake_case). */
public record PlaylistAnalysisRequestDto(List<PlaylistTrackInfoDto> tracks) {
}
