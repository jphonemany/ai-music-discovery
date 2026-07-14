package com.aimusicdiscovery.backend.dto;

/** POST /api/playlists/{previewId}/regenerate-track request body: 0-based index of the track to replace. */
public record RegenerateTrackRequestDto(int position) {
}
