package com.aimusicdiscovery.backend.spotify.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Recently-played uses cursor pagination (before/after), not offset - no "total". */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SpotifyCursorPage<T>(List<T> items, String next) {
}
