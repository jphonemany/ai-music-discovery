package com.aimusicdiscovery.backend.recommendation.dto;

import java.util.List;

/** Mirrors app/prompt_parser.py's PlaylistPreferences exactly (snake_case). */
public record PlaylistPreferencesDto(
    String mood,
    String energy,
    List<String> genres,
    String vocal_preference,
    double novelty_level,
    double familiarity_level
) {
}
