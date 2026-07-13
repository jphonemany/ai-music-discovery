package com.aimusicdiscovery.backend.recommendation;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.aimusicdiscovery.backend.recommendation.dto.RankRequest;
import com.aimusicdiscovery.backend.recommendation.dto.RankResponse;
import com.aimusicdiscovery.backend.web.error.ApiException;

/** Talks to the internal-only Python recommendation-service (never exposed to the frontend directly). */
@Component
public class RecommendationServiceClient {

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
}
