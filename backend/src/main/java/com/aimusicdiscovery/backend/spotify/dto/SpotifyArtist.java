package com.aimusicdiscovery.backend.spotify.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * The full Artist object (returned by top-artists and GET /v1/artists). The
 * simplified artist object nested inside tracks does NOT include genres/
 * popularity/images - see SpotifyIngestionService's batch-backfill step.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SpotifyArtist(
    String id,
    String name,
    List<String> genres,
    Integer popularity,
    List<SpotifyImage> images,
    ExternalUrls external_urls
) {
    public String primaryImageUrl() {
        return images == null || images.isEmpty() ? null : images.get(0).url();
    }

    public String spotifyUrl() {
        return external_urls == null ? null : external_urls.spotify();
    }
}
