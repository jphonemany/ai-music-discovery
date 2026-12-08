package com.aimusicdiscovery.backend.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * POST /api/playlists/generate request body (api-contract.md §7). The prompt is
 * capped so one request can't push an arbitrarily large text through the LLM
 * and into the database.
 */
public record PlaylistGenerateRequestDto(
    @NotBlank(message = "Describe the playlist you want.")
    @Size(max = PlaylistGenerateRequestDto.MAX_PROMPT_LENGTH,
        message = "Keep the prompt under " + PlaylistGenerateRequestDto.MAX_PROMPT_LENGTH + " characters.")
    String prompt,
    @Valid PlaylistControlsDto controls
) {
    public static final int MAX_PROMPT_LENGTH = 500;
}
