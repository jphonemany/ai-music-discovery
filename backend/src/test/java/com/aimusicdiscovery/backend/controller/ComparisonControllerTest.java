package com.aimusicdiscovery.backend.controller;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import com.aimusicdiscovery.backend.dto.TasteComparisonDto;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.security.CurrentUserService;
import com.aimusicdiscovery.backend.service.TasteAnalysisService;

@WebMvcTest(controllers = ComparisonController.class)
@org.springframework.context.annotation.Import(SecurityConfig.class)
@TestPropertySource(properties = {
    "app.cors.allowed-origins=http://127.0.0.1:5173"
})
class ComparisonControllerTest {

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
    void compareSnapshots_withoutSession_isRejected() throws Exception {
        mockMvc.perform(get("/api/comparisons/snapshots?from=2026-01-01&to=2026-02-01"))
            .andExpect(status().is4xxClientError());
    }

    @Test
    void compareSnapshots_delegatesToServiceAndReturnsTheDiff() throws Exception {
        User user = user();
        when(currentUserService.require()).thenReturn(user);
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 2, 1);
        TasteComparisonDto comparison = new TasteComparisonDto(
            from, to, 15, -5, 0, 10, List.of("jazz"), List.of("pop"), List.of("New Artist"), List.of("Known Artist"));
        when(tasteAnalysisService.compareSnapshots(user, from, to)).thenReturn(comparison);

        mockMvc.perform(get("/api/comparisons/snapshots?from=2026-01-01&to=2026-02-01").with(authentication(AUTH)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.genreDiversityScoreDelta").value(15))
            .andExpect(jsonPath("$.artistDiversityScoreDelta").value(-5))
            .andExpect(jsonPath("$.newGenres[0]").value("jazz"))
            .andExpect(jsonPath("$.droppedGenres[0]").value("pop"))
            .andExpect(jsonPath("$.newArtistNames[0]").value("New Artist"))
            .andExpect(jsonPath("$.droppedArtistNames[0]").value("Known Artist"));
    }
}
