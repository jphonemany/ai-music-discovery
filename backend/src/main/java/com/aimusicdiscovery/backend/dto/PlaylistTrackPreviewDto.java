package com.aimusicdiscovery.backend.dto;

import java.util.List;

import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.recommendation.dto.RankedCandidateDto;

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
    public static PlaylistTrackPreviewDto from(Track track, RankedCandidateDto candidate) {
        return new PlaylistTrackPreviewDto(
            TrackDto.from(track), candidate.recommendation_score(), candidate.content_similarity(),
            candidate.taste_match(), candidate.novelty_score(), candidate.popularity_score(),
            candidate.confidence_score(), candidate.matched_seed_artist(), candidate.matched_tags());
    }
}
