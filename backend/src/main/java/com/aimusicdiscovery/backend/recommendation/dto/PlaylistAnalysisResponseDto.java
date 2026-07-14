package com.aimusicdiscovery.backend.recommendation.dto;

import java.util.List;

/** Mirrors app/playlist_analysis.py's PlaylistAnalysisResponse exactly (snake_case). */
public record PlaylistAnalysisResponseDto(
    Double genre_consistency,
    String genre_consistency_note,
    List<String> top_genres,
    List<NearDuplicatePairDto> near_duplicate_pairs
) {
}
