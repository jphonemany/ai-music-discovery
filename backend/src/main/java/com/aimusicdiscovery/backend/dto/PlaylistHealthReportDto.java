package com.aimusicdiscovery.backend.dto;

import java.util.List;

/** All sub-scores are 0-100, higher is always better, matching TasteProfileDto's convention. */
public record PlaylistHealthReportDto(
    double healthScore,
    Integer genreConsistencyScore,
    String genreConsistencyNote,
    List<String> topGenres,
    int artistRepetitionScore,
    Integer popularityBalanceScore,
    String popularityBalanceNote,
    int duplicateRateScore,
    int duplicateCount,
    int discoveryBalanceScore,
    List<String> strengths,
    List<String> weaknesses,
    List<String> suggestions
) {
}
