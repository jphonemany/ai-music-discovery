package com.aimusicdiscovery.backend.recommendation.dto;

import java.util.List;

/** Mirrors app/recommendations.py's RankResponse exactly (snake_case). */
public record RankResponse(List<RankedCandidateDto> candidates) {
}
