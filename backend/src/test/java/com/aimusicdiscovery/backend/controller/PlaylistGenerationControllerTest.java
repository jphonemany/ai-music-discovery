package com.aimusicdiscovery.backend.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import com.aimusicdiscovery.backend.dto.PlaylistPreferencesResponseDto;
import com.aimusicdiscovery.backend.dto.PlaylistPreviewDto;
import com.aimusicdiscovery.backend.dto.PlaylistTrackPreviewDto;
import com.aimusicdiscovery.backend.dto.TrackDto;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.security.CurrentUserService;
import com.aimusicdiscovery.backend.service.PlaylistGenerationService;

@WebMvcTest(controllers = PlaylistGenerationController.class)
@org.springframework.context.annotation.Import(SecurityConfig.class)
@TestPropertySource(properties = {
    "app.cors.allowed-origins=http://127.0.0.1:5173"
})
class PlaylistGenerationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private CurrentUserService currentUserService;

    @MockBean
    private PlaylistGenerationService playlistGenerationService;

    private static final Authentication AUTH = new UsernamePasswordAuthenticationToken(
        5L, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

    private User user() {
        User u = new User("spotify-user-5");
        u.setId(5L);
        return u;
    }

    private PlaylistPreviewDto preview() {
        Track track = new Track("t1", "Best Song", "Candidate Artist");
        track.setId(10L);
        PlaylistTrackPreviewDto trackPreview = new PlaylistTrackPreviewDto(
            TrackDto.from(track), 0.72, 0.8, 0.6, 0.5, 0.7, 0.9, "Seed One", List.of("pop"));
        PlaylistPreferencesResponseDto prefs = new PlaylistPreferencesResponseDto(
            "happy", "medium", List.of("pop"), null, 0.5, 0.5);
        return new PlaylistPreviewDto("something happy", prefs, List.of(trackPreview));
    }

    @Test
    void generate_withoutSession_isRejected() throws Exception {
        mockMvc.perform(post("/api/playlists/generate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"prompt\":\"something happy\"}"))
            .andExpect(status().is4xxClientError());
    }

    @Test
    void generate_returnsPreviewWithParsedPreferencesAndTracks() throws Exception {
        User user = user();
        when(currentUserService.require()).thenReturn(user);
        when(playlistGenerationService.generatePreview(eq(user), eq("something happy"), any()))
            .thenReturn(preview());

        mockMvc.perform(post("/api/playlists/generate")
                .with(authentication(AUTH))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"prompt\":\"something happy\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.prompt").value("something happy"))
            .andExpect(jsonPath("$.parsedPreferences.mood").value("happy"))
            .andExpect(jsonPath("$.tracks[0].track.title").value("Best Song"))
            .andExpect(jsonPath("$.tracks[0].recommendationScore").value(0.72));
    }

    @Test
    void generate_passesControlsThrough() throws Exception {
        User user = user();
        when(currentUserService.require()).thenReturn(user);
        when(playlistGenerationService.generatePreview(eq(user), eq("something happy"), any()))
            .thenReturn(preview());

        mockMvc.perform(post("/api/playlists/generate")
                .with(authentication(AUTH))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"prompt\":\"something happy\",\"controls\":{\"discoveryLevel\":0.8,\"length\":5}}"))
            .andExpect(status().isOk());
    }
}
