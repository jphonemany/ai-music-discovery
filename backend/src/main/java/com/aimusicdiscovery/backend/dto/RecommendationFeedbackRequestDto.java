package com.aimusicdiscovery.backend.dto;

/** Matches the documented POST /api/recommendations/{id}/feedback body (api-contract.md §5/§10). */
public record RecommendationFeedbackRequestDto(String feedbackType) {
}
