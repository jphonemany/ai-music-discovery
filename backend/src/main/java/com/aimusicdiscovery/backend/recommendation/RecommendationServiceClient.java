package com.aimusicdiscovery.backend.recommendation;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.aimusicdiscovery.backend.recommendation.dto.ExplanationRequestDto;
import com.aimusicdiscovery.backend.recommendation.dto.ExplanationResponseDto;
import com.aimusicdiscovery.backend.recommendation.dto.PlaylistAnalysisRequestDto;
import com.aimusicdiscovery.backend.recommendation.dto.PlaylistAnalysisResponseDto;
import com.aimusicdiscovery.backend.recommendation.dto.PlaylistPreferencesDto;
import com.aimusicdiscovery.backend.recommendation.dto.PromptParseRequestDto;
import com.aimusicdiscovery.backend.recommendation.dto.RankRequest;
import com.aimusicdiscovery.backend.recommendation.dto.RankResponse;
import com.aimusicdiscovery.backend.web.error.ApiException;

/** Talks to the internal-only Python recommendation-service (never exposed to the frontend directly). */
@Component
public class RecommendationServiceClient {

    private static final Logger log = LoggerFactory.getLogger(RecommendationServiceClient.class);

    private final RestClient recommendationServiceRestClient;

    public RecommendationServiceClient(RestClient recommendationServiceRestClient) {
        this.recommendationServiceRestClient = recommendationServiceRestClient;
    }

    public RankResponse rank(RankRequest request) {
        try {
            return recommendationServiceRestClient.post()
                .uri("/recommendations/rank")
                .body(request)
                .retrieve()
                .body(RankResponse.class);
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "RECOMMENDATION_SERVICE_UNAVAILABLE",
                "The recommendation service is unavailable: " + e.getMessage());
        }
    }

    /**
     * Best-effort: unlike rank(), a failure here never breaks recommendation
     * generation (recommendation-design.md §4 point 4 - "the app never blocks
     * on the LLM being available"). Callers fall back to the deterministic
     * template on empty Optional, same as when Ollama itself is unreachable.
     */
    public Optional<String> generateExplanation(ExplanationRequestDto request) {
        try {
            ExplanationResponseDto response = recommendationServiceRestClient.post()
                .uri("/explanations/generate")
                .body(request)
                .retrieve()
                .body(ExplanationResponseDto.class);
            return response == null ? Optional.empty() : Optional.ofNullable(response.explanation());
        } catch (RestClientException e) {
            log.info("Explanation generation unavailable, falling back to template: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /** NL playlist generation (recommendation-design.md §5) - unlike explanations, a failure here is a real error: without preferences there's nothing to constrain the playlist generation by. */
    public PlaylistPreferencesDto parsePrompt(String prompt) {
        try {
            return recommendationServiceRestClient.post()
                .uri("/prompt/parse")
                .body(new PromptParseRequestDto(prompt))
                .retrieve()
                .body(PlaylistPreferencesDto.class);
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "RECOMMENDATION_SERVICE_UNAVAILABLE",
                "The recommendation service is unavailable: " + e.getMessage());
        }
    }

    /**
     * Best-effort, like generateExplanation(): this only covers 2 of the 5
     * health-score components (genre consistency, near-duplicates), so a
     * meaningful partial score is still possible without it - callers fall
     * back to genreConsistency=null+note and exact-duplicate-only detection.
     */
    public Optional<PlaylistAnalysisResponseDto> analyzePlaylistContent(PlaylistAnalysisRequestDto request) {
        try {
            return Optional.ofNullable(recommendationServiceRestClient.post()
                .uri("/playlists/analyze")
                .body(request)
                .retrieve()
                .body(PlaylistAnalysisResponseDto.class));
        } catch (RestClientException e) {
            log.info("Playlist content analysis (genre consistency, near-duplicates) unavailable: {}", e.getMessage());
            return Optional.empty();
        }
    }
}
