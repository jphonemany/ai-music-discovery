package com.aimusicdiscovery.backend.dto;

import jakarta.validation.constraints.NotNull;

/** POST /api/playlists/save-to-spotify request body (api-contract.md §7). */
public record SaveToSpotifyRequestDto(@NotNull Long previewId) {
}
