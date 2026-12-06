package com.aimusicdiscovery.backend.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * Optional manual overrides on top of the AI-parsed prompt (api-contract.md §7); any field may be null.
 *
 * Bounded to what the UI's sliders allow. Without these limits a hand-crafted
 * request could ask for length -1 (Python slices off the last candidate) or
 * 100000 (one Spotify search per candidate, draining the app's shared Spotify
 * rate limit for every user).
 */
public record PlaylistControlsDto(
    @DecimalMin("0.0") @DecimalMax("1.0") Double discoveryLevel,
    @DecimalMin("0.0") @DecimalMax("1.0") Double genreDiversity,
    @DecimalMin("0.0") @DecimalMax("1.0") Double familiarity,
    @Min(PlaylistControlsDto.MIN_LENGTH) @Max(PlaylistControlsDto.MAX_LENGTH) Integer length
) {
    public static final int MIN_LENGTH = 5;
    public static final int MAX_LENGTH = 50;
}
