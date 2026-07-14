package com.aimusicdiscovery.backend.recommendation.dto;

import java.util.List;

/** Mirrors app/recommendations.py's RankRequest exactly (snake_case). */
public record RankRequest(
    List<SeedArtistDto> seed_artists,
    List<String> known_artist_names,
    WeightsDto weights,
    int limit,
    // NL playlist generation only (recommendation-design.md §5) - null for
    // plain Stage 6/7 recommendation-feed requests.
    PlaylistPreferencesDto preferences
) {
}
