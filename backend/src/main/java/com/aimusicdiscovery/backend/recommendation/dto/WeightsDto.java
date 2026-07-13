package com.aimusicdiscovery.backend.recommendation.dto;

import com.aimusicdiscovery.backend.entity.RecommendationWeights;

/** Mirrors app/scoring.py's Weights dataclass fields exactly (snake_case). */
public record WeightsDto(
    double similarity_weight,
    double taste_weight,
    double discovery_weight,
    double popularity_weight,
    double repetition_weight
) {
    public static WeightsDto from(RecommendationWeights w) {
        return new WeightsDto(
            w.getSimilarityWeight(), w.getTasteWeight(), w.getDiscoveryWeight(),
            w.getPopularityWeight(), w.getRepetitionWeight());
    }
}
