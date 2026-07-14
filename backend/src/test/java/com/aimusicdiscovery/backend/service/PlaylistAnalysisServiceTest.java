package com.aimusicdiscovery.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.aimusicdiscovery.backend.dto.PlaylistHealthReportDto;
import com.aimusicdiscovery.backend.entity.ListeningEvent;
import com.aimusicdiscovery.backend.entity.Playlist;
import com.aimusicdiscovery.backend.entity.PlaylistAnalysis;
import com.aimusicdiscovery.backend.entity.PlaylistTrack;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.recommendation.RecommendationServiceClient;
import com.aimusicdiscovery.backend.recommendation.dto.NearDuplicatePairDto;
import com.aimusicdiscovery.backend.recommendation.dto.PlaylistAnalysisRequestDto;
import com.aimusicdiscovery.backend.recommendation.dto.PlaylistAnalysisResponseDto;
import com.aimusicdiscovery.backend.repository.PlaylistAnalysisRepository;
import com.aimusicdiscovery.backend.repository.PlaylistRepository;
import com.aimusicdiscovery.backend.repository.PlaylistTrackRepository;
import com.aimusicdiscovery.backend.web.error.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;

class PlaylistAnalysisServiceTest {

    private PlaylistRepository playlistRepository;
    private PlaylistTrackRepository playlistTrackRepository;
    private PlaylistAnalysisRepository playlistAnalysisRepository;
    private SpotifyIngestionService ingestionService;
    private RecommendationServiceClient recommendationServiceClient;
    private PlaylistAnalysisService service;
    private User user;
    private Playlist playlist;

    @BeforeEach
    void setUp() {
        playlistRepository = mock(PlaylistRepository.class);
        playlistTrackRepository = mock(PlaylistTrackRepository.class);
        playlistAnalysisRepository = mock(PlaylistAnalysisRepository.class);
        ingestionService = mock(SpotifyIngestionService.class);
        recommendationServiceClient = mock(RecommendationServiceClient.class);
        service = new PlaylistAnalysisService(
            playlistRepository, playlistTrackRepository, playlistAnalysisRepository,
            ingestionService, recommendationServiceClient, new ObjectMapper());

        user = new User("spotify-user-1");
        user.setId(1L);

        playlist = new Playlist(user, "spotify-playlist-1", "My Playlist");
        playlist.setId(5L);
        playlist.setSnapshotId("snap1");

        when(playlistRepository.findById(5L)).thenReturn(Optional.of(playlist));
        when(ingestionService.syncPlaylistMetadata(user, playlist)).thenReturn(playlist);
        when(ingestionService.syncTopTracks(user, "medium_term")).thenReturn(List.of());
        when(ingestionService.syncRecentlyPlayed(user)).thenReturn(List.of());
        when(playlistAnalysisRepository.findByPlaylistAndSpotifySnapshotId(any(), any())).thenReturn(Optional.empty());
        when(recommendationServiceClient.analyzePlaylistContent(any())).thenReturn(Optional.empty());
    }

    private Track track(long id, String spotifyTrackId, String title, String artistName, Integer popularity) {
        Track t = new Track(spotifyTrackId, title, artistName);
        t.setId(id);
        t.setPopularity(popularity);
        return t;
    }

    private void withTracks(Track... tracks) {
        List<PlaylistTrack> playlistTracks = new java.util.ArrayList<>();
        for (int i = 0; i < tracks.length; i++) {
            playlistTracks.add(new PlaylistTrack(playlist, tracks[i], i));
        }
        when(playlistTrackRepository.findByPlaylistOrderByIdPositionAsc(playlist)).thenReturn(playlistTracks);
    }

    @Test
    void analyze_unknownPlaylist_throwsNotFound() {
        when(playlistRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.analyze(user, 999L))
            .isInstanceOf(ApiException.class);
    }

    @Test
    void analyze_playlistOwnedByAnotherUser_throwsNotFound() {
        User otherUser = new User("someone-else");
        otherUser.setId(2L);

        assertThatThrownBy(() -> service.analyze(otherUser, 5L))
            .isInstanceOf(ApiException.class);
    }

    @Test
    void analyze_emptyPlaylist_throwsValidationError() {
        withTracks();

        assertThatThrownBy(() -> service.analyze(user, 5L))
            .isInstanceOf(ApiException.class);
    }

    @Test
    void analyze_cachedAnalysisForCurrentSnapshot_isReusedWithoutRecomputing() throws Exception {
        withTracks(track(10L, "t1", "Song", "Artist", 50));
        ObjectMapper mapper = new ObjectMapper();
        PlaylistHealthReportDto cachedReport = new PlaylistHealthReportDto(
            77, null, null, List.of(), 90, null, null, 100, 0, 60, List.of(), List.of(), List.of());
        PlaylistAnalysis cached = new PlaylistAnalysis(playlist, "snap1", 77, mapper.writeValueAsString(cachedReport));
        when(playlistAnalysisRepository.findByPlaylistAndSpotifySnapshotId(playlist, "snap1"))
            .thenReturn(Optional.of(cached));

        PlaylistHealthReportDto result = service.analyze(user, 5L);

        assertThat(result.healthScore()).isEqualTo(77);
        verify(recommendationServiceClient, never()).analyzePlaylistContent(any());
        verify(playlistAnalysisRepository, never()).save(any());
    }

    @Test
    void analyze_noArtistRepetitionAndNoDuplicates_scoresHigh() {
        // 10 distinct artists rather than 3: with only a handful of tracks, even an
        // even one-track-per-artist split still carries a non-trivial HHI floor
        // (1/n), so this needs enough tracks for the repetition score to actually
        // approach 100.
        Track[] tracks = new Track[10];
        for (int i = 0; i < 10; i++) {
            tracks[i] = track(10L + i, "t" + i, "Song " + i, "Artist " + i, 50);
        }
        withTracks(tracks);

        PlaylistHealthReportDto report = service.analyze(user, 5L);

        assertThat(report.artistRepetitionScore()).isGreaterThanOrEqualTo(85);
        assertThat(report.duplicateRateScore()).isEqualTo(100);
        assertThat(report.duplicateCount()).isZero();
        assertThat(report.weaknesses()).noneMatch(w -> w.contains("top 3 artists"));
    }

    @Test
    void analyze_heavyArtistRepetition_flagsWeaknessAndLowersScore() {
        withTracks(
            track(10L, "t1", "Song One", "Artist A", 50),
            track(11L, "t2", "Song Two", "Artist A", 50),
            track(12L, "t3", "Song Three", "Artist A", 50),
            track(13L, "t4", "Song Four", "Artist A", 50));

        PlaylistHealthReportDto report = service.analyze(user, 5L);

        assertThat(report.artistRepetitionScore()).isLessThan(50);
        assertThat(report.weaknesses()).anyMatch(w -> w.contains("top 3 artists"));
        assertThat(report.suggestions()).anyMatch(s -> s.toLowerCase().contains("artist"));
    }

    @Test
    void analyze_exactDuplicateTrackId_isDetectedAndLowersScore() {
        Track sameTrack = track(10L, "t1", "Song One", "Artist A", 50);
        withTracks(sameTrack, sameTrack, track(12L, "t3", "Song Three", "Artist C", 50));

        PlaylistHealthReportDto report = service.analyze(user, 5L);

        assertThat(report.duplicateCount()).isEqualTo(1);
        assertThat(report.duplicateRateScore()).isLessThan(100);
        assertThat(report.weaknesses()).anyMatch(w -> w.contains("duplicate"));
    }

    @Test
    void analyze_nearDuplicatesFromPython_areMergedIntoDuplicateCount() {
        Track trackA = track(10L, "t1", "Song (Radio Edit)", "Artist A", 50);
        Track trackB = track(11L, "t2", "Song (Album Version)", "Artist A", 50);
        withTracks(trackA, trackB);
        when(recommendationServiceClient.analyzePlaylistContent(any())).thenReturn(Optional.of(
            new PlaylistAnalysisResponseDto(null, "No Last.fm tag data available for the artists in this playlist.",
                List.of(), List.of(new NearDuplicatePairDto("t1", "t2")))));

        PlaylistHealthReportDto report = service.analyze(user, 5L);

        assertThat(report.duplicateCount()).isEqualTo(1);
    }

    @Test
    void analyze_pythonUnavailable_stillReturnsPartialScoreWithGenreConsistencyNull() {
        withTracks(track(10L, "t1", "Song", "Artist A", 50));

        PlaylistHealthReportDto report = service.analyze(user, 5L);

        assertThat(report.genreConsistencyScore()).isNull();
        assertThat(report.genreConsistencyNote()).isNotBlank();
        assertThat(report.healthScore()).isBetween(0.0, 100.0);
    }

    @Test
    void analyze_genreConsistencyFromPython_isCarriedThroughToReport() {
        withTracks(track(10L, "t1", "Song", "Artist A", 50));
        when(recommendationServiceClient.analyzePlaylistContent(any())).thenReturn(Optional.of(
            new PlaylistAnalysisResponseDto(0.9, null, List.of("k-pop", "pop"), List.of())));

        PlaylistHealthReportDto report = service.analyze(user, 5L);

        assertThat(report.genreConsistencyScore()).isEqualTo(90);
        assertThat(report.topGenres()).containsExactly("k-pop", "pop");
        assertThat(report.strengths()).anyMatch(s -> s.contains("k-pop"));
    }

    @Test
    void analyze_tooFewTracksWithPopularityData_reportsPopularityBalanceAsNull() {
        withTracks(
            track(10L, "t1", "Song One", "Artist A", null),
            track(11L, "t2", "Song Two", "Artist B", null),
            track(12L, "t3", "Song Three", "Artist C", 50));

        PlaylistHealthReportDto report = service.analyze(user, 5L);

        assertThat(report.popularityBalanceScore()).isNull();
        assertThat(report.popularityBalanceNote()).isNotBlank();
    }

    @Test
    void analyze_consistentPopularity_scoresHighWithNoNote() {
        withTracks(
            track(10L, "t1", "Song One", "Artist A", 50),
            track(11L, "t2", "Song Two", "Artist B", 52),
            track(12L, "t3", "Song Three", "Artist C", 48));

        PlaylistHealthReportDto report = service.analyze(user, 5L);

        assertThat(report.popularityBalanceScore()).isGreaterThan(90);
        assertThat(report.popularityBalanceNote()).isNull();
    }

    @Test
    void analyze_discoveryBalance_allTracksAlreadyKnown_scoresLowWithWeakness() {
        Track known1 = track(10L, "t1", "Song One", "Artist A", 50);
        Track known2 = track(11L, "t2", "Song Two", "Artist B", 50);
        withTracks(known1, known2);
        when(ingestionService.syncTopTracks(user, "medium_term")).thenReturn(List.of(known1, known2));

        PlaylistHealthReportDto report = service.analyze(user, 5L);

        assertThat(report.discoveryBalanceScore()).isLessThan(50);
        assertThat(report.weaknesses()).anyMatch(w -> w.contains("familiar"));
    }

    @Test
    void analyze_discoveryBalance_countsRecentlyPlayedAsKnownToo() {
        Track known = track(10L, "t1", "Song One", "Artist A", 50);
        withTracks(known, track(11L, "t2", "Song Two", "Artist B", 50), track(12L, "t3", "Song Three", "Artist C", 50));
        ListeningEvent event = new ListeningEvent(user, known, Instant.now(), ListeningEvent.Source.RECENTLY_PLAYED);
        when(ingestionService.syncRecentlyPlayed(user)).thenReturn(List.of(event));

        PlaylistHealthReportDto report = service.analyze(user, 5L);

        // 1 of 3 tracks known -> new fraction 2/3, above the [0.3, 0.5] band, so this should
        // ramp down from 1.0 rather than sit at the peak - just assert it's not the perfect score.
        assertThat(report.discoveryBalanceScore()).isLessThan(100);
    }

    @Test
    void analyze_persistsResultForFutureSnapshotLookup() {
        withTracks(track(10L, "t1", "Song", "Artist A", 50));

        service.analyze(user, 5L);

        verify(playlistAnalysisRepository).save(any());
    }

    @Test
    void analyze_reSyncsTracksOnlyWhenSnapshotChanged() {
        playlist.setSnapshotId("snap-old");
        withTracks(track(10L, "t1", "Song", "Artist A", 50));
        List<PlaylistTrack> existingTracks = playlistTrackRepository.findByPlaylistOrderByIdPositionAsc(playlist);
        Playlist updatedPlaylist = new Playlist(user, "spotify-playlist-1", "My Playlist");
        updatedPlaylist.setId(5L);
        updatedPlaylist.setSnapshotId("snap-new");
        when(ingestionService.syncPlaylistMetadata(user, playlist)).thenReturn(updatedPlaylist);
        when(playlistTrackRepository.findByPlaylistOrderByIdPositionAsc(updatedPlaylist)).thenReturn(existingTracks);

        service.analyze(user, 5L);

        verify(ingestionService).syncPlaylistTracks(user, updatedPlaylist);
    }
}
