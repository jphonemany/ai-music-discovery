package com.aimusicdiscovery.backend.recommendation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.aimusicdiscovery.backend.recommendation.dto.ExplanationRequestDto;
import com.aimusicdiscovery.backend.recommendation.dto.PlaylistAnalysisRequestDto;
import com.aimusicdiscovery.backend.recommendation.dto.PlaylistAnalysisResponseDto;
import com.aimusicdiscovery.backend.recommendation.dto.RankRequest;
import com.aimusicdiscovery.backend.recommendation.dto.RankResponse;
import com.aimusicdiscovery.backend.web.error.ApiException;

/**
 * rank() and parsePrompt() are load-bearing (recommendation generation has
 * nothing to fall back to without them) so they must throw ApiException on
 * failure. generateExplanation() and analyzePlaylistContent() are documented
 * as best-effort ("never throw, degrade gracefully" -
 * recommendation-design.md §4 point 4 / class javadoc) - these tests pin down
 * that contract, which previously had zero coverage.
 */
class RecommendationServiceClientTest {

    private MockRestServiceServer mockServer;
    private RecommendationServiceClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://localhost:8000");
        mockServer = MockRestServiceServer.bindTo(builder).build();
        client = new RecommendationServiceClient(builder.build());
    }

    private RankRequest emptyRankRequest() {
        return new RankRequest(List.of(), List.of(), null, 10, null);
    }

    @Test
    void rank_returnsParsedResponseOnSuccess() {
        mockServer.expect(requestTo("http://localhost:8000/recommendations/rank"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess("{\"candidates\":[]}", MediaType.APPLICATION_JSON));

        RankResponse response = client.rank(emptyRankRequest());

        assertThat(response.candidates()).isEmpty();
        mockServer.verify();
    }

    @Test
    void rank_throwsApiExceptionWhenServiceUnavailable_loadBearingCall() {
        mockServer.expect(requestTo("http://localhost:8000/recommendations/rank"))
            .andRespond(withServerError());

        assertThatThrownBy(() -> client.rank(emptyRankRequest()))
            .isInstanceOf(ApiException.class)
            .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo("RECOMMENDATION_SERVICE_UNAVAILABLE"));
    }

    @Test
    void generateExplanation_returnsExplanationOnSuccess() {
        mockServer.expect(requestTo("http://localhost:8000/explanations/generate"))
            .andExpect(method(HttpMethod.POST))
            .andRespond(withSuccess("{\"explanation\":\"Because you like similar artists.\"}", MediaType.APPLICATION_JSON));

        Optional<String> result = client.generateExplanation(
            new ExplanationRequestDto("Artist", "Seed Artist", List.of("rock"), 0.5));

        assertThat(result).contains("Because you like similar artists.");
    }

    @Test
    void generateExplanation_returnsEmptyInsteadOfThrowingWhenServiceUnavailable_degradesGracefully() {
        mockServer.expect(requestTo("http://localhost:8000/explanations/generate"))
            .andRespond(withServerError());

        Optional<String> result = client.generateExplanation(
            new ExplanationRequestDto("Artist", "Seed Artist", List.of("rock"), 0.5));

        assertThat(result).isEmpty();
    }

    @Test
    void parsePrompt_throwsApiExceptionWhenServiceUnavailable_loadBearingCall() {
        mockServer.expect(requestTo("http://localhost:8000/prompt/parse"))
            .andRespond(withServerError());

        assertThatThrownBy(() -> client.parsePrompt("chill focus music"))
            .isInstanceOf(ApiException.class)
            .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo("RECOMMENDATION_SERVICE_UNAVAILABLE"));
    }

    @Test
    void analyzePlaylistContent_returnsEmptyInsteadOfThrowingWhenServiceUnavailable_degradesGracefully() {
        mockServer.expect(requestTo("http://localhost:8000/playlists/analyze"))
            .andRespond(withServerError());

        Optional<PlaylistAnalysisResponseDto> result =
            client.analyzePlaylistContent(new PlaylistAnalysisRequestDto(List.of()));

        assertThat(result).isEmpty();
    }
}
