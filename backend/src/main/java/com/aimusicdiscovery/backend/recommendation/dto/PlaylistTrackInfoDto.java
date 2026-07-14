package com.aimusicdiscovery.backend.recommendation.dto;

/** Mirrors app/playlist_analysis.py's PlaylistTrackInfo exactly (snake_case). */
public record PlaylistTrackInfoDto(String spotify_track_id, String title, String primary_artist_name) {
}
