package com.aimusicdiscovery.backend.spotify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SpotifySnapshotResponse(String snapshot_id) {
}
