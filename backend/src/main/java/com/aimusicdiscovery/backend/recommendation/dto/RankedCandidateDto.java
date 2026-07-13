package com.aimusicdiscovery.backend.recommendation.dto;

import java.util.List;

/** Mirrors app/recommendations.py's RankedCandidate exactly (snake_case). */
public record RankedCandidateDto(
    String artist_name,
    String matched_seed_artist,
    List<String> matched_tags,
    int hop_distance,
    double content_similarity,
    double taste_match,
    double novelty_score,
    double popularity_score,
    double repetition_penalty,
    double recommendation_score,
    double confidence_score
) {
}
