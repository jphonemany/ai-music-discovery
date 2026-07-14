package com.aimusicdiscovery.backend.dto;

/** POST /api/playlists/save-to-spotify request body (api-contract.md §7). */
public record SaveToSpotifyRequestDto(Long previewId) {
}
