package com.aimusicdiscovery.backend.dto;

import java.time.Instant;
import java.util.List;

import com.aimusicdiscovery.backend.entity.Recommendation;
import com.fasterxml.jackson.databind.ObjectMapper;

public record RecommendationDto(
    Long id,
    TrackDto track,
    double recommendationScore,
    double similarityScore,
    double tasteMatch,
    double noveltyScore,
    double popularityScore,
    double repetitionPenalty,
    double confidenceScore,
    String matchedSeedArtist,
    List<String> matchedTags,
    Integer hopDistance,
    String explanation,
    String context,
    Instant generatedAt
) {
    public static RecommendationDto from(Recommendation r, ObjectMapper objectMapper) {
        Evidence evidence = parseEvidence(r.getEvidenceJson(), objectMapper);
        return new RecommendationDto(
            r.getId(), TrackDto.from(r.getTrack()), r.getRecommendationScore(), r.getSimilarityScore(),
            evidence.tasteMatch(), r.getNoveltyScore(), r.getPopularityScore(), r.getRepetitionPenalty(),
            r.getConfidenceScore(), evidence.matchedSeedArtist(), evidence.matchedTags(), evidence.hopDistance(),
            r.getExplanation(), r.getContext(), r.getGeneratedAt());
    }

    private static Evidence parseEvidence(String json, ObjectMapper objectMapper) {
        try {
            return objectMapper.readValue(json, Evidence.class);
        } catch (Exception e) {
            return new Evidence(null, List.of(), null, 0.0);
        }
    }

    // Mirrors RecommendationService.RecommendationEvidence - the record it serializes into evidence_json.
    private record Evidence(String matchedSeedArtist, List<String> matchedTags, Integer hopDistance, double tasteMatch) {
    }
}
