package com.aimusicdiscovery.backend.dto;

import java.util.List;

import com.aimusicdiscovery.backend.recommendation.dto.PlaylistPreferencesDto;

/** Frontend-facing (camelCase) mirror of PlaylistPreferencesDto - shows the user what was understood from their prompt. */
public record PlaylistPreferencesResponseDto(
    String mood,
    String energy,
    List<String> genres,
    String vocalPreference,
    double noveltyLevel,
    double familiarityLevel
) {
    public static PlaylistPreferencesResponseDto from(PlaylistPreferencesDto p) {
        return new PlaylistPreferencesResponseDto(
            p.mood(), p.energy(), p.genres(), p.vocal_preference(), p.novelty_level(), p.familiarity_level());
    }
}
