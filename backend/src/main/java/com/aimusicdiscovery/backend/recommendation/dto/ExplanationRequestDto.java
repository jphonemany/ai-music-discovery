package com.aimusicdiscovery.backend.recommendation.dto;

import java.util.List;

/** Mirrors app/explanations.py's ExplanationRequest exactly (snake_case). */
public record ExplanationRequestDto(
    String artist_name,
    String matched_seed_artist,
    List<String> matched_tags,
    double novelty_score
) {
}
