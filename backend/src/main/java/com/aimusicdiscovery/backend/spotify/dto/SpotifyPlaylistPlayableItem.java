package com.aimusicdiscovery.backend.spotify.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Shape of the `item` object inside a playlist's `items.items[]` entries.
 * Playlists can hold both tracks and podcast episodes, distinguished by the
 * `episode`/`track` boolean flags Spotify includes on every entry - episodes
 * don't have the same album/artists shape, so they're filtered out via
 * {@link #isTrack()} before ever being converted to a {@link SpotifyTrack}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SpotifyPlaylistPlayableItem(
    String id,
    String name,
    List<SpotifySimplifiedArtist> artists,
    SpotifyAlbum album,
    Integer popularity,
    Integer duration_ms,
    boolean explicit,
    String preview_url,
    ExternalUrls external_urls,
    Boolean episode
) {
    public boolean isTrack() {
        return !Boolean.TRUE.equals(episode);
    }

    public SpotifyTrack toTrack() {
        return new SpotifyTrack(id, name, artists, album, popularity, duration_ms, explicit, preview_url, external_urls);
    }
}
