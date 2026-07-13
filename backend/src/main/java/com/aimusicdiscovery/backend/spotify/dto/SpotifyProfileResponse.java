package com.aimusicdiscovery.backend.spotify.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SpotifyProfileResponse(
    String id,
    @JsonProperty("display_name") String displayName,
    String email,
    List<Image> images
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Image(String url) {
    }

    public String primaryImageUrl() {
        return images == null || images.isEmpty() ? null : images.get(0).url();
    }
}
