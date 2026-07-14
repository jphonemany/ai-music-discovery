package com.aimusicdiscovery.backend.recommendation.dto;

/** Mirrors app/playlist_analysis.py's NearDuplicatePair exactly (snake_case). */
public record NearDuplicatePairDto(String track_id_a, String track_id_b) {
}
