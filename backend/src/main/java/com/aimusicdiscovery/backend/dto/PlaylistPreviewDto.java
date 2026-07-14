package com.aimusicdiscovery.backend.dto;

import java.util.List;

public record PlaylistPreviewDto(
    String prompt,
    PlaylistPreferencesResponseDto parsedPreferences,
    List<PlaylistTrackPreviewDto> tracks
) {
}
