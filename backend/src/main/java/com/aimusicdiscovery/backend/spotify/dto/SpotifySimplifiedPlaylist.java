package com.aimusicdiscovery.backend.spotify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SpotifySimplifiedPlaylist(
    String id,
    String name,
    String description,
    String snapshot_id
) {
}
