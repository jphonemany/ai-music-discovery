package com.aimusicdiscovery.backend.spotify.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** Spotify calls the nested playable content `item`, not `track` (playlists can hold episodes too). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SpotifyPlaylistTrackItem(@JsonProperty("item") SpotifyPlaylistPlayableItem item) {
}
