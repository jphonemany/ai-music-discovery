package com.aimusicdiscovery.backend.recommendation.dto;

import java.util.List;

/** Mirrors app/recommendations.py's RankRequest exactly (snake_case). */
public record RankRequest(
    List<SeedArtistDto> seed_artists,
    List<String> known_artist_names,
    WeightsDto weights,
    int limit
) {
}
