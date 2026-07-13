package com.aimusicdiscovery.backend.dto;

import com.aimusicdiscovery.backend.entity.Playlist;

public record PlaylistSummaryDto(
    Long id,
    String spotifyPlaylistId,
    String name,
    String description,
    boolean isGenerated
) {
    public static PlaylistSummaryDto from(Playlist playlist) {
        return new PlaylistSummaryDto(
            playlist.getId(), playlist.getSpotifyPlaylistId(), playlist.getName(),
            playlist.getDescription(), playlist.isGenerated());
    }
}
