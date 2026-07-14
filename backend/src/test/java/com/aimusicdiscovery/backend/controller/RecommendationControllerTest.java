package com.aimusicdiscovery.backend.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.aimusicdiscovery.backend.config.SecurityConfig;
import com.aimusicdiscovery.backend.entity.Recommendation;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.security.CurrentUserService;
import com.aimusicdiscovery.backend.service.RecommendationService;

@WebMvcTest(controllers = RecommendationController.class)
@org.springframework.context.annotation.Import(SecurityConfig.class)
@TestPropertySource(properties = {
    "app.cors.allowed-origins=http://127.0.0.1:5173"
})
class RecommendationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private CurrentUserService currentUserService;

    @MockBean
    private RecommendationService recommendationService;

    private static final Authentication AUTH = new UsernamePasswordAuthenticationToken(
        4L, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

    private User user() {
        User u = new User("spotify-user-4");
        u.setId(4L);
        return u;
    }

    private Recommendation recommendation(User user) {
        Track track = new Track("t1", "Best Song", "Candidate Artist");
        track.setId(10L);
        Recommendation rec = new Recommendation(user, track, Recommendation.Context.GENERAL);
        rec.setId(100L);
        rec.setRecommendationScore(0.72);
        rec.setSimilarityScore(0.8);
        rec.setNoveltyScore(0.5);
        rec.setPopularityScore(0.7);
        rec.setRepetitionPenalty(0.0);
        rec.setConfidenceScore(0.9);
        rec.setEvidenceJson(
            "{\"matchedSeedArtist\":\"Seed One\",\"matchedTags\":[\"j-pop\"],\"hopDistance\":1,\"tasteMatch\":0.6}");
        rec.setGeneratedAt(Instant.parse("2026-07-13T12:00:00Z"));
        return rec;
    }

    @Test
    void feed_withoutSession_isRejected() throws Exception {
        mockMvc.perform(get("/api/recommendations"))
            .andExpect(status().is4xxClientError());
    }

    @Test
    void feed_returnsPersistedRecommendationsWithEvidence() throws Exception {
        User user = user();
        when(currentUserService.require()).thenReturn(user);
        when(recommendationService.getFeed(user)).thenReturn(List.of(recommendation(user)));

        mockMvc.perform(get("/api/recommendations").with(authentication(AUTH)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].track.title").value("Best Song"))
            .andExpect(jsonPath("$[0].recommendationScore").value(0.72))
            .andExpect(jsonPath("$[0].tasteMatch").value(0.6))
            .andExpect(jsonPath("$[0].matchedSeedArtist").value("Seed One"))
            .andExpect(jsonPath("$[0].matchedTags[0]").value("j-pop"));
    }

    @Test
    void generate_triggersNewPassAndReturnsResults() throws Exception {
        User user = user();
        when(currentUserService.require()).thenReturn(user);
        when(recommendationService.generate(user)).thenReturn(List.of(recommendation(user)));

        mockMvc.perform(post("/api/recommendations/generate").with(authentication(AUTH)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].confidenceScore").value(0.9));
    }

    @Test
    void feedback_delegatesToServiceAndReturnsNoContent() throws Exception {
        User user = user();
        when(currentUserService.require()).thenReturn(user);

        mockMvc.perform(post("/api/recommendations/100/feedback").with(authentication(AUTH))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"feedbackType\":\"too_similar\"}"))
            .andExpect(status().isNoContent());

        verify(recommendationService).submitFeedback(user, 100L, "too_similar");
    }

    @Test
    void feedback_withoutSession_isRejected() throws Exception {
        mockMvc.perform(post("/api/recommendations/100/feedback")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"feedbackType\":\"like\"}"))
            .andExpect(status().is4xxClientError());
    }
}
