package com.aimusicdiscovery.backend.controller;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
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
import com.aimusicdiscovery.backend.entity.Artist;
import com.aimusicdiscovery.backend.entity.ListeningEvent;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.UserRepository;
import com.aimusicdiscovery.backend.security.CurrentUserService;
import com.aimusicdiscovery.backend.service.SpotifyIngestionService;

@WebMvcTest(controllers = UserController.class)
@org.springframework.context.annotation.Import(SecurityConfig.class)
@TestPropertySource(properties = {
    "app.cors.allowed-origins=http://127.0.0.1:5173"
})
class UserControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private CurrentUserService currentUserService;

    @MockBean
    private SpotifyIngestionService ingestionService;

    @MockBean
    private UserRepository userRepository;

    private static final Authentication AUTH = new UsernamePasswordAuthenticationToken(
        3L, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

    @Test
    void me_withoutSession_isRejected() throws Exception {
        mockMvc.perform(get("/api/users/me"))
            .andExpect(status().is4xxClientError());
    }

    @Test
    void me_withAuthenticatedSession_returnsProfile() throws Exception {
        User user = new User("spotify-user-3");
        user.setId(3L);
        user.setDisplayName("Authenticated User");
        when(currentUserService.require()).thenReturn(user);

        mockMvc.perform(get("/api/users/me").with(authentication(AUTH)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.displayName").value("Authenticated User"))
            .andExpect(jsonPath("$.spotifyUserId").value("spotify-user-3"));
    }

    @Test
    void topArtists_withValidRange_returnsArtists() throws Exception {
        User user = new User("spotify-user-3");
        user.setId(3L);
        when(currentUserService.require()).thenReturn(user);
        Artist artist = new Artist("a1", "Test Artist");
        when(ingestionService.syncTopArtists(user, "short_term")).thenReturn(List.of(artist));

        mockMvc.perform(get("/api/users/me/top-artists").param("range", "short_term").with(authentication(AUTH)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].name").value("Test Artist"));
    }

    @Test
    void topArtists_withInvalidRange_returnsValidationError() throws Exception {
        User user = new User("spotify-user-3");
        user.setId(3L);
        when(currentUserService.require()).thenReturn(user);

        mockMvc.perform(get("/api/users/me/top-artists").param("range", "not-a-real-range").with(authentication(AUTH)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void topTracks_defaultsToMediumTermWhenRangeOmitted() throws Exception {
        User user = new User("spotify-user-3");
        user.setId(3L);
        when(currentUserService.require()).thenReturn(user);
        Track track = new Track("t1", "Test Track", "Test Artist");
        when(ingestionService.syncTopTracks(user, "medium_term")).thenReturn(List.of(track));

        mockMvc.perform(get("/api/users/me/top-tracks").with(authentication(AUTH)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].title").value("Test Track"));
    }

    @Test
    void recentlyPlayed_returnsTrackAndPlayedAt() throws Exception {
        User user = new User("spotify-user-3");
        user.setId(3L);
        when(currentUserService.require()).thenReturn(user);
        Track track = new Track("t1", "Recent Track", "Recent Artist");
        Instant playedAt = Instant.parse("2026-07-13T01:00:00Z");
        ListeningEvent event = new ListeningEvent(user, track, playedAt, ListeningEvent.Source.RECENTLY_PLAYED);
        when(ingestionService.syncRecentlyPlayed(user)).thenReturn(List.of(event));

        mockMvc.perform(get("/api/users/me/recently-played").with(authentication(AUTH)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].track.title").value("Recent Track"))
            .andExpect(jsonPath("$[0].playedAt").exists());
    }

    @Test
    void deleteAccount_withoutSession_isRejected() throws Exception {
        mockMvc.perform(delete("/api/users/me"))
            .andExpect(status().is4xxClientError());

        verify(userRepository, never()).delete(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void deleteAccount_withAuthenticatedSession_deletesTheUserAndReturnsNoContent() throws Exception {
        User user = new User("spotify-user-3");
        user.setId(3L);
        when(currentUserService.require()).thenReturn(user);

        mockMvc.perform(delete("/api/users/me").with(authentication(AUTH)))
            .andExpect(status().isNoContent());

        verify(userRepository).delete(user);
    }
}
