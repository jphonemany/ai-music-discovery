package com.aimusicdiscovery.backend.spotify.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SpotifyTrack(
    String id,
    String name,
    List<SpotifySimplifiedArtist> artists,
    SpotifyAlbum album,
    Integer popularity,
    Integer duration_ms,
    boolean explicit,
    String preview_url,
    ExternalUrls external_urls
) {
    public String spotifyUrl() {
        return external_urls == null ? null : external_urls.spotify();
    }

    public String primaryArtistName() {
        return artists == null || artists.isEmpty() ? "Unknown Artist" : artists.get(0).name();
    }

    public String primaryArtistId() {
        return artists == null || artists.isEmpty() ? null : artists.get(0).id();
    }
}
