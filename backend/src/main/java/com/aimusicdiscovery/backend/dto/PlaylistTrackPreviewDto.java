package com.aimusicdiscovery.backend.dto;

import java.util.List;

/**
 * One track in an unsaved playlist preview (api-contract.md §7 - "returns a
 * preview candidate list, not yet saved"). Deliberately has no `explanation`
 * field: calling Ollama once per candidate here (a full playlist can be
 * dozens of tracks) would multiply Stage 7's per-call latency across the
 * whole batch, so Stage 8 shows only the evidence line, not AI prose.
 */
public record PlaylistTrackPreviewDto(
    TrackDto track,
    double recommendationScore,
    double similarityScore,
    double tasteMatch,
    double noveltyScore,
    double popularityScore,
    double confidenceScore,
    String matchedSeedArtist,
    List<String> matchedTags
) {
}
