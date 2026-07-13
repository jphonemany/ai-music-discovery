package com.aimusicdiscovery.backend.controller;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.aimusicdiscovery.backend.config.SecurityConfig;
import com.aimusicdiscovery.backend.entity.TasteSnapshot;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.security.CurrentUserService;
import com.aimusicdiscovery.backend.service.TasteAnalysisService;
import com.aimusicdiscovery.backend.service.TasteProfile;

@WebMvcTest(controllers = TasteController.class)
@org.springframework.context.annotation.Import(SecurityConfig.class)
@TestPropertySource(properties = {
    "app.cors.allowed-origins=http://127.0.0.1:5173"
})
class TasteControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private CurrentUserService currentUserService;

    @MockBean
    private TasteAnalysisService tasteAnalysisService;

    private static final Authentication AUTH = new UsernamePasswordAuthenticationToken(
        3L, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

    private User user() {
        User u = new User("spotify-user-3");
        u.setId(3L);
        return u;
    }

    @Test
    void profile_withoutSession_isRejected() throws Exception {
        mockMvc.perform(get("/api/taste/profile"))
            .andExpect(status().is4xxClientError());
    }

    @Test
    void profile_returnsComputedScores() throws Exception {
        User user = user();
        when(currentUserService.require()).thenReturn(user);
        TasteProfile profile = new TasteProfile(
            "j-pop", 72, null, 61, 58, null, null, "Insufficient history: need at least one prior taste snapshot...",
            50, null, "Balanced genre listener with moderately exploratory taste", 0.24, List.of());
        when(tasteAnalysisService.getProfile(user)).thenReturn(profile);

        mockMvc.perform(get("/api/taste/profile").with(authentication(AUTH)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.topGenre").value("j-pop"))
            .andExpect(jsonPath("$.genreDiversityScore").value(72))
            .andExpect(jsonPath("$.discoveryScore").doesNotExist())
            .andExpect(jsonPath("$.discoveryScoreNote").exists())
            .andExpect(jsonPath("$.listeningStyle").value("Balanced genre listener with moderately exploratory taste"));
    }

    @Test
    void genres_returnsDistributionFromProfile() throws Exception {
        User user = user();
        when(currentUserService.require()).thenReturn(user);
        TasteProfile profile = new TasteProfile(
            "j-pop", 72, null, 61, 58, null, null, null, 50, null, "style", 0.24,
            List.of(new TasteProfile.GenreWeight("j-pop", 0.6), new TasteProfile.GenreWeight("j-rock", 0.4)));
        when(tasteAnalysisService.getProfile(user)).thenReturn(profile);

        mockMvc.perform(get("/api/taste/genres").with(authentication(AUTH)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].genre").value("j-pop"))
            .andExpect(jsonPath("$[0].weight").value(0.6));
    }

    @Test
    void history_returnsPastSnapshots() throws Exception {
        User user = user();
        when(currentUserService.require()).thenReturn(user);
        TasteSnapshot snapshot = new TasteSnapshot(user, LocalDate.of(2026, 7, 1));
        snapshot.setGenreDiversityScore(70);
        when(tasteAnalysisService.getHistory(user)).thenReturn(List.of(snapshot));

        mockMvc.perform(get("/api/taste/history").with(authentication(AUTH)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].genreDiversityScore").value(70))
            .andExpect(jsonPath("$[0].snapshotDate").value("2026-07-01"));
    }

    @Test
    void forceSnapshot_returnsFreshProfile() throws Exception {
        User user = user();
        when(currentUserService.require()).thenReturn(user);
        TasteProfile profile = new TasteProfile(
            "j-pop", 72, null, 61, 58, null, 40, null, 50, null, "style", 0.24, List.of());
        when(tasteAnalysisService.forceSnapshot(user)).thenReturn(profile);

        mockMvc.perform(post("/api/taste/snapshots").with(authentication(AUTH)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.discoveryScore").value(40));
    }
}
