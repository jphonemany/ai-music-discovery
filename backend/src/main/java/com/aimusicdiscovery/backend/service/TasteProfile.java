package com.aimusicdiscovery.backend.service;

import java.util.List;

/**
 * Service-level result of a taste computation. Every nullable field is null
 * (never a fabricated number) exactly when the underlying data is insufficient
 * to compute it - see recommendation-design.md §7 for which cases apply to
 * which field.
 */
public record TasteProfile(
    String topGenre,
    Integer genreDiversityScore,
    String genreDiversityScoreNote,
    Integer artistDiversityScore,
    Integer explorationIndex,
    String explorationIndexNote,
    Integer discoveryScore,
    String discoveryScoreNote,
    Integer familiarityScore,
    String familiarityScoreNote,
    String listeningStyle,
    Double topArtistConcentration,
    List<GenreWeight> genreDistribution
) {
    public record GenreWeight(String genre, double weight) {
    }
}
