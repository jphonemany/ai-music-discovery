package com.aimusicdiscovery.backend.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * "Quantifying what changed" (FR-12) between two of a user's own taste
 * snapshots. Score deltas are toScore-fromScore, null if either side's score
 * is null (see recommendation-design.md §7 for when a score is unavailable).
 */
public record TasteComparisonDto(
    LocalDate fromDate,
    LocalDate toDate,
    Integer genreDiversityScoreDelta,
    Integer artistDiversityScoreDelta,
    Integer discoveryScoreDelta,
    Integer familiarityScoreDelta,
    List<String> newGenres,
    List<String> droppedGenres,
    List<String> newArtistNames,
    List<String> droppedArtistNames
) {
}
