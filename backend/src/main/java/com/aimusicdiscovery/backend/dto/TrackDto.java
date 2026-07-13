package com.aimusicdiscovery.backend.dto;

import com.aimusicdiscovery.backend.entity.Track;

public record TrackDto(
    Long id,
    String spotifyTrackId,
    String title,
    String artistName,
    String albumName,
    Integer popularity,
    Integer durationMs,
    boolean explicit,
    String imageUrl,
    String externalUrl,
    String previewUrl
) {
    public static TrackDto from(Track track) {
        return new TrackDto(
            track.getId(), track.getSpotifyTrackId(), track.getTitle(), track.getArtistName(),
            track.getAlbumName(), track.getPopularity(), track.getDurationMs(), track.isExplicit(),
            track.getImageUrl(), track.getExternalUrl(), track.getPreviewUrl());
    }
}
