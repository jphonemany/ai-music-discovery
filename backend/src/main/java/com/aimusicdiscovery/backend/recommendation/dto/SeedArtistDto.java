package com.aimusicdiscovery.backend.recommendation.dto;

/** Field names are snake_case to match the Python service's Pydantic JSON exactly (same convention as spotify.dto). */
public record SeedArtistDto(String name, String spotify_artist_id, int rank) {
}
