package com.aimusicdiscovery.backend.spotify.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Spotify's standard offset-paginated response shape (top items, playlists, playlist tracks). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SpotifyPage<T>(
    List<T> items,
    String next,
    Integer total,
    Integer limit,
    Integer offset
) {
}
