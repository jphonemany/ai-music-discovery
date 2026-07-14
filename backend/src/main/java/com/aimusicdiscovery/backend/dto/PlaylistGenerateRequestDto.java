package com.aimusicdiscovery.backend.dto;

/** POST /api/playlists/generate request body (api-contract.md §7). */
public record PlaylistGenerateRequestDto(String prompt, PlaylistControlsDto controls) {
}
