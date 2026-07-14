package com.aimusicdiscovery.backend.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;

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
import com.aimusicdiscovery.backend.dto.PlaylistHealthReportDto;
import com.aimusicdiscovery.backend.entity.Playlist;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.PlaylistRepository;
import com.aimusicdiscovery.backend.repository.PlaylistTrackRepository;
import com.aimusicdiscovery.backend.security.CurrentUserService;
import com.aimusicdiscovery.backend.service.PlaylistAnalysisService;
import com.aimusicdiscovery.backend.service.SpotifyIngestionService;

@WebMvcTest(controllers = PlaylistController.class)
@org.springframework.context.annotation.Import(SecurityConfig.class)
@TestPropertySource(properties = {
    "app.cors.allowed-origins=http://127.0.0.1:5173"
})
class PlaylistControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private CurrentUserService currentUserService;

    @MockBean
    private SpotifyIngestionService ingestionService;

    @MockBean
    private PlaylistRepository playlistRepository;

    @MockBean
    private PlaylistTrackRepository playlistTrackRepository;

    @MockBean
    private PlaylistAnalysisService playlistAnalysisService;

    private static final Authentication AUTH = new UsernamePasswordAuthenticationToken(
        3L, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));

    @Test
    void playlists_returnsSummaries() throws Exception {
        User user = new User("spotify-user-3");
        user.setId(3L);
        when(currentUserService.require()).thenReturn(user);
        Playlist playlist = new Playlist(user, "p1", "My Playlist");
        when(ingestionService.syncPlaylists(user)).thenReturn(List.of(playlist));

        mockMvc.perform(get("/api/playlists").with(authentication(AUTH)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].name").value("My Playlist"));
    }

    @Test
    void playlistDetail_forUnknownId_returns404() throws Exception {
        User user = new User("spotify-user-3");
        user.setId(3L);
        when(currentUserService.require()).thenReturn(user);
        when(playlistRepository.findById(999L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/playlists/999").with(authentication(AUTH)))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void playlistDetail_forAnotherUsersPlaylist_returns404() throws Exception {
        User owner = new User("spotify-user-owner");
        owner.setId(99L);
        User requester = new User("spotify-user-3");
        requester.setId(3L);
        when(currentUserService.require()).thenReturn(requester);

        Playlist othersPlaylist = new Playlist(owner, "p2", "Not Yours");
        othersPlaylist.setId(5L);
        when(playlistRepository.findById(5L)).thenReturn(Optional.of(othersPlaylist));

        mockMvc.perform(get("/api/playlists/5").with(authentication(AUTH)))
            .andExpect(status().isNotFound());
    }

    @Test
    void playlistDetail_syncsTracksWhenSnapshotChanged() throws Exception {
        User user = new User("spotify-user-3");
        user.setId(3L);
        when(currentUserService.require()).thenReturn(user);

        Playlist playlist = new Playlist(user, "p3", "Playlist Three");
        playlist.setId(7L);
        playlist.setSnapshotId("snapshot-old");
        when(playlistRepository.findById(7L)).thenReturn(Optional.of(playlist));
        when(playlistTrackRepository.findByPlaylistOrderByIdPositionAsc(playlist)).thenReturn(List.of());

        Playlist updated = new Playlist(user, "p3", "Playlist Three");
        updated.setId(7L);
        updated.setSnapshotId("snapshot-new");
        when(ingestionService.syncPlaylistMetadata(user, playlist)).thenReturn(updated);
        when(ingestionService.syncPlaylistTracks(user, updated)).thenReturn(updated);

        mockMvc.perform(get("/api/playlists/7").with(authentication(AUTH)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.playlist.name").value("Playlist Three"));
    }

    @Test
    void analyzePlaylist_delegatesToServiceAndReturnsReport() throws Exception {
        User user = new User("spotify-user-3");
        user.setId(3L);
        when(currentUserService.require()).thenReturn(user);
        PlaylistHealthReportDto report = new PlaylistHealthReportDto(
            82, 90, null, List.of("pop"), 75, 88, null, 100, 0, 70, List.of(), List.of(), List.of());
        when(playlistAnalysisService.analyze(user, 7L)).thenReturn(report);

        mockMvc.perform(post("/api/playlists/7/analyze").with(authentication(AUTH)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.healthScore").value(82))
            .andExpect(jsonPath("$.genreConsistencyScore").value(90));
    }
}
