package com.aimusicdiscovery.backend.dto;

/** Optional manual overrides on top of the AI-parsed prompt (api-contract.md §7); any field may be null. */
public record PlaylistControlsDto(
    Double discoveryLevel,
    Double genreDiversity,
    Double familiarity,
    Integer length
) {
}
