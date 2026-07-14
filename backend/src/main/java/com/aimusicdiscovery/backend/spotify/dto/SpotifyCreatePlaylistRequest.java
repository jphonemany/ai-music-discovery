package com.aimusicdiscovery.backend.spotify.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record SpotifyCreatePlaylistRequest(
    String name,
    String description,
    @JsonProperty("public") boolean isPublic
) {
}
