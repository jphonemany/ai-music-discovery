package com.aimusicdiscovery.backend.spotify.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SpotifyAlbum(String name, List<SpotifyImage> images) {
    public String primaryImageUrl() {
        return images == null || images.isEmpty() ? null : images.get(0).url();
    }
}
