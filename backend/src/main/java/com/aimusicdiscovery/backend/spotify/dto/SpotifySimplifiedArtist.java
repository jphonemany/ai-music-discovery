package com.aimusicdiscovery.backend.spotify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** The abbreviated artist reference nested inside track objects - no genres/popularity/images. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SpotifySimplifiedArtist(String id, String name) {
}
