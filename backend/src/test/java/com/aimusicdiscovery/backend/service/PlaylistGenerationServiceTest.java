package com.aimusicdiscovery.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.OptimisticLockingFailureException;

import com.aimusicdiscovery.backend.dto.PlaylistControlsDto;
import com.aimusicdiscovery.backend.dto.PlaylistPreviewDto;
import com.aimusicdiscovery.backend.dto.PlaylistSummaryDto;
import com.aimusicdiscovery.backend.entity.Artist;
import com.aimusicdiscovery.backend.entity.Playlist;
import com.aimusicdiscovery.backend.entity.PlaylistPreview;
import com.aimusicdiscovery.backend.entity.RecommendationWeights;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.recommendation.RecommendationServiceClient;
import com.aimusicdiscovery.backend.recommendation.dto.PlaylistPreferencesDto;
import com.aimusicdiscovery.backend.recommendation.dto.RankRequest;
import com.aimusicdiscovery.backend.recommendation.dto.RankResponse;
import com.aimusicdiscovery.backend.recommendation.dto.RankedCandidateDto;
import com.aimusicdiscovery.backend.repository.PlaylistPreviewRepository;
import com.aimusicdiscovery.backend.repository.PlaylistRepository;
import com.aimusicdiscovery.backend.repository.PlaylistTrackRepository;
import com.aimusicdiscovery.backend.repository.RecommendationWeightsRepository;
import com.aimusicdiscovery.backend.repository.TrackRepository;
import com.aimusicdiscovery.backend.spotify.SpotifyApiClient;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyPlaylistCreated;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyTrack;
import com.aimusicdiscovery.backend.web.error.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;

class PlaylistGenerationServiceTest {

    private SpotifyIngestionService ingestionService;
    private SpotifyTokenService spotifyTokenService;
    private SpotifyApiClient spotifyApiClient;
    private RecommendationServiceClient recommendationServiceClient;
    private RecommendationWeightsRepository weightsRepository;
    private PlaylistPreviewRepository playlistPreviewRepository;
    private PlaylistRepository playlistRepository;
    private PlaylistTrackRepository playlistTrackRepository;
    private TrackRepository trackRepository;
    private PlaylistGenerationService service;
    private User user;

    @BeforeEach
    void setUp() {
        ingestionService = mock(SpotifyIngestionService.class);
        spotifyTokenService = mock(SpotifyTokenService.class);
        spotifyApiClient = mock(SpotifyApiClient.class);
        recommendationServiceClient = mock(RecommendationServiceClient.class);
        weightsRepository = mock(RecommendationWeightsRepository.class);
        playlistPreviewRepository = mock(PlaylistPreviewRepository.class);
        playlistRepository = mock(PlaylistRepository.class);
        playlistTrackRepository = mock(PlaylistTrackRepository.class);
        trackRepository = mock(TrackRepository.class);
        service = new PlaylistGenerationService(
            ingestionService, spotifyTokenService, spotifyApiClient, recommendationServiceClient, weightsRepository,
            playlistPreviewRepository, playlistRepository, playlistTrackRepository, trackRepository, new ObjectMapper());

        user = new User("spotify-user-1");
        user.setId(1L);

        when(spotifyTokenService.getValidAccessToken(user)).thenReturn("token");
        when(weightsRepository.findByUser(user)).thenReturn(Optional.empty());
        when(weightsRepository.findByUserIsNull()).thenReturn(Optional.of(defaultWeights()));
        when(recommendationServiceClient.parsePrompt(anyString())).thenReturn(parsedPreferences());
        when(playlistPreviewRepository.save(any())).thenAnswer(inv -> {
            PlaylistPreview preview = inv.getArgument(0);
            if (preview.getId() == null) {
                preview.setId(100L);
            }
            return preview;
        });
    }

    private RecommendationWeights defaultWeights() {
        RecommendationWeights weights = new RecommendationWeights();
        weights.setSimilarityWeight(0.35);
        weights.setTasteWeight(0.30);
        weights.setDiscoveryWeight(0.15);
        weights.setPopularityWeight(0.10);
        weights.setRepetitionWeight(0.10);
        return weights;
    }

    private PlaylistPreferencesDto parsedPreferences() {
        return new PlaylistPreferencesDto("happy", "medium", List.of("pop"), null, 0.5, 0.5);
    }

    private Artist artist(String spotifyId, String name) {
        return new Artist(spotifyId, name);
    }

    private RankedCandidateDto candidate(String artistName) {
        return new RankedCandidateDto(
            artistName, "Seed One", List.of("pop"), 1, 0.8, 0.6, 0.5, 0.7, 0.0, 0.72, 0.9);
    }

    private Track trackWithId(long id, String spotifyTrackId, String title, String artistName) {
        Track track = new Track(spotifyTrackId, title, artistName);
        track.setId(id);
        return track;
    }

    @Test
    void generatePreview_noTopArtists_stillParsesPromptButReturnsEmptyTrackList() {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of());

        PlaylistPreviewDto preview = service.generatePreview(user, "something chill", null);

        assertThat(preview.tracks()).isEmpty();
        assertThat(preview.prompt()).isEqualTo("something chill");
        assertThat(preview.parsedPreferences().mood()).isEqualTo("happy");
        assertThat(preview.id()).isEqualTo(100L);
        verify(recommendationServiceClient).parsePrompt("something chill");
    }

    @Test
    void generatePreview_sendsParsedPreferencesInRankRequest() {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of(artist("a1", "Seed One")));
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of()));

        service.generatePreview(user, "something happy", null);

        ArgumentCaptor<RankRequest> captor = ArgumentCaptor.forClass(RankRequest.class);
        verify(recommendationServiceClient).rank(captor.capture());
        assertThat(captor.getValue().preferences().mood()).isEqualTo("happy");
        assertThat(captor.getValue().limit()).isEqualTo(20);
    }

    @Test
    void generatePreview_discoveryLevelControlOverridesParsedNoveltyLevel() {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of(artist("a1", "Seed One")));
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of()));
        PlaylistControlsDto controls = new PlaylistControlsDto(0.9, null, null, null);

        service.generatePreview(user, "something", controls);

        ArgumentCaptor<RankRequest> captor = ArgumentCaptor.forClass(RankRequest.class);
        verify(recommendationServiceClient).rank(captor.capture());
        assertThat(captor.getValue().preferences().novelty_level()).isEqualTo(0.9);
        assertThat(captor.getValue().preferences().familiarity_level()).isCloseTo(0.1, within(1e-9));
    }

    @Test
    void generatePreview_familiarityControlOverridesNoveltyLevelWhenDiscoveryLevelAbsent() {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of(artist("a1", "Seed One")));
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of()));
        PlaylistControlsDto controls = new PlaylistControlsDto(null, null, 0.8, null);

        service.generatePreview(user, "something", controls);

        ArgumentCaptor<RankRequest> captor = ArgumentCaptor.forClass(RankRequest.class);
        verify(recommendationServiceClient).rank(captor.capture());
        assertThat(captor.getValue().preferences().novelty_level()).isCloseTo(0.2, within(1e-9));
    }

    @Test
    void generatePreview_discoveryLevelWinsWhenBothDiscoveryAndFamiliarityGiven() {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of(artist("a1", "Seed One")));
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of()));
        PlaylistControlsDto controls = new PlaylistControlsDto(0.7, null, 0.8, null);

        service.generatePreview(user, "something", controls);

        ArgumentCaptor<RankRequest> captor = ArgumentCaptor.forClass(RankRequest.class);
        verify(recommendationServiceClient).rank(captor.capture());
        assertThat(captor.getValue().preferences().novelty_level()).isEqualTo(0.7);
    }

    @Test
    void generatePreview_lengthControlOverridesDefaultLimit() {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of(artist("a1", "Seed One")));
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of()));
        PlaylistControlsDto controls = new PlaylistControlsDto(null, null, null, 5);

        service.generatePreview(user, "something", controls);

        ArgumentCaptor<RankRequest> captor = ArgumentCaptor.forClass(RankRequest.class);
        verify(recommendationServiceClient).rank(captor.capture());
        assertThat(captor.getValue().limit()).isEqualTo(5);
    }

    @Test
    void generatePreview_resolvesCandidatesToSpotifyTracksAndPersistsPreview() {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of(artist("a1", "Seed One")));
        RankedCandidateDto candidate = candidate("Candidate Artist");
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of(candidate)));
        SpotifyTrack spotifyTrack = new SpotifyTrack("t1", "Best Song", List.of(), null, 50, 200000, false, null, null);
        when(spotifyApiClient.searchTrackByArtist("token", "Candidate Artist")).thenReturn(Optional.of(spotifyTrack));
        Track track = trackWithId(10L, "t1", "Best Song", "Candidate Artist");
        when(ingestionService.upsertTrack(spotifyTrack)).thenReturn(track);
        when(trackRepository.findAllById(any())).thenReturn(List.of(track));

        PlaylistPreviewDto preview = service.generatePreview(user, "something", null);

        assertThat(preview.tracks()).hasSize(1);
        assertThat(preview.tracks().get(0).track().title()).isEqualTo("Best Song");
        assertThat(preview.tracks().get(0).recommendationScore()).isEqualTo(0.72);
        assertThat(preview.tracks().get(0).matchedSeedArtist()).isEqualTo("Seed One");
        assertThat(preview.id()).isEqualTo(100L);
    }

    @Test
    void generatePreview_skipsCandidateWhenSpotifySearchFindsNoTrack() {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of(artist("a1", "Seed One")));
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of(candidate("Ghost Artist"))));
        when(spotifyApiClient.searchTrackByArtist(anyString(), eq("Ghost Artist"))).thenReturn(Optional.empty());

        PlaylistPreviewDto preview = service.generatePreview(user, "something", null);

        assertThat(preview.tracks()).isEmpty();
    }

    @Test
    void regenerateTrack_replacesTheTrackAtTheGivenPosition() {
        Track originalTrack = trackWithId(10L, "t1", "Original Song", "Original Artist");
        PlaylistPreview preview = existingPreviewWith(originalTrack, candidate("Original Artist"));
        when(playlistPreviewRepository.findByIdAndUser(100L, user)).thenReturn(Optional.of(preview));
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of(artist("a1", "Seed One")));

        RankedCandidateDto replacement = candidate("Replacement Artist");
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of(replacement)));
        SpotifyTrack spotifyTrack = new SpotifyTrack("t2", "New Song", List.of(), null, 50, 200000, false, null, null);
        when(spotifyApiClient.searchTrackByArtist("token", "Replacement Artist")).thenReturn(Optional.of(spotifyTrack));
        Track newTrack = trackWithId(11L, "t2", "New Song", "Replacement Artist");
        when(ingestionService.upsertTrack(spotifyTrack)).thenReturn(newTrack);

        // findAllById is called twice with different id sets (once to look up
        // known-artist exclusions before the swap, once to build the response
        // DTO after) - resolve by the actual requested ids each time rather
        // than returning a fixed list.
        List<Track> knownTracks = List.of(originalTrack, newTrack);
        when(trackRepository.findAllById(any())).thenAnswer(inv -> {
            Iterable<Long> ids = inv.getArgument(0);
            List<Track> result = new java.util.ArrayList<>();
            for (Long id : ids) {
                knownTracks.stream().filter(t -> t.getId().equals(id)).findFirst().ifPresent(result::add);
            }
            return result;
        });

        PlaylistPreviewDto updated = service.regenerateTrack(user, 100L, 0);

        assertThat(updated.tracks()).hasSize(1);
        assertThat(updated.tracks().get(0).track().title()).isEqualTo("New Song");

        ArgumentCaptor<RankRequest> captor = ArgumentCaptor.forClass(RankRequest.class);
        verify(recommendationServiceClient).rank(captor.capture());
        assertThat(captor.getValue().known_artist_names()).contains("Original Artist");
    }

    @Test
    void regenerateTrack_rejectsOutOfRangePosition() {
        PlaylistPreview preview = existingPreviewWith(trackWithId(10L, "t1", "Song", "Artist"), candidate("Artist"));
        when(playlistPreviewRepository.findByIdAndUser(100L, user)).thenReturn(Optional.of(preview));

        assertThatThrownBy(() -> service.regenerateTrack(user, 100L, 5))
            .isInstanceOf(ApiException.class);
    }

    @Test
    void regenerateTrack_unknownPreview_throwsNotFound() {
        when(playlistPreviewRepository.findByIdAndUser(999L, user)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.regenerateTrack(user, 999L, 0))
            .isInstanceOf(ApiException.class);
    }

    @Test
    void saveToSpotify_createsPlaylistAddsTracksAndDeletesPreview() {
        Track track = trackWithId(10L, "t1", "Best Song", "Candidate Artist");
        PlaylistPreview preview = existingPreviewWith(track, candidate("Candidate Artist"));
        preview.setPrompt("something happy");
        when(playlistPreviewRepository.findByIdAndUser(100L, user)).thenReturn(Optional.of(preview));
        when(trackRepository.findAllById(any())).thenReturn(List.of(track));
        when(spotifyApiClient.createPlaylist(eq("token"), anyString(), anyString()))
            .thenReturn(new SpotifyPlaylistCreated("spotify-playlist-1", "AI Playlist: something happy", "snap1"));
        when(spotifyApiClient.addTracksToPlaylist(eq("token"), eq("spotify-playlist-1"), any()))
            .thenReturn("snap2");
        when(playlistRepository.save(any())).thenAnswer(inv -> {
            Playlist p = inv.getArgument(0);
            p.setId(5L);
            return p;
        });

        PlaylistSummaryDto result = service.saveToSpotify(user, 100L);

        assertThat(result.spotifyPlaylistId()).isEqualTo("spotify-playlist-1");
        assertThat(result.isGenerated()).isTrue();
        verify(spotifyApiClient).addTracksToPlaylist("token", "spotify-playlist-1", List.of("spotify:track:t1"));
        verify(playlistTrackRepository, times(1)).save(any());
        verify(playlistPreviewRepository).delete(preview);
    }

    @Test
    void saveToSpotify_emptyPreview_throwsValidationError() {
        PlaylistPreview preview = existingPreviewWith();
        when(playlistPreviewRepository.findByIdAndUser(100L, user)).thenReturn(Optional.of(preview));

        assertThatThrownBy(() -> service.saveToSpotify(user, 100L))
            .isInstanceOf(ApiException.class);
        verify(spotifyApiClient, never()).createPlaylist(any(), any(), any());
    }

    @Test
    void regenerateTrack_concurrentModification_translatesToCleanConflictError() {
        Track originalTrack = trackWithId(10L, "t1", "Song", "Artist");
        PlaylistPreview preview = existingPreviewWith(originalTrack, candidate("Artist"));
        when(playlistPreviewRepository.findByIdAndUser(100L, user)).thenReturn(Optional.of(preview));
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of(artist("a1", "Seed One")));
        when(trackRepository.findAllById(any())).thenReturn(List.of(originalTrack));
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of(candidate("Replacement"))));
        SpotifyTrack spotifyTrack = new SpotifyTrack("t2", "New Song", List.of(), null, 50, 200000, false, null, null);
        when(spotifyApiClient.searchTrackByArtist("token", "Replacement")).thenReturn(Optional.of(spotifyTrack));
        when(ingestionService.upsertTrack(spotifyTrack)).thenReturn(trackWithId(11L, "t2", "New Song", "Replacement"));
        // Simulates a concurrent save-to-spotify deleting this preview mid-flight.
        // doThrow(...).when(...) rather than when(...).thenThrow(...): the setUp()
        // stub for save() is a thenAnswer, and re-stubbing via when(mock.save(any()))
        // would actually invoke that existing answer during registration (any()
        // passes a null placeholder), NPE-ing on preview.getId() before the new
        // stub is even registered.
        org.mockito.Mockito.doThrow(new OptimisticLockingFailureException("stale"))
            .when(playlistPreviewRepository).save(any());

        assertThatThrownBy(() -> service.regenerateTrack(user, 100L, 0))
            .isInstanceOf(ApiException.class)
            .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(org.springframework.http.HttpStatus.CONFLICT));
    }

    @Test
    void saveToSpotify_concurrentModification_translatesToCleanConflictError() {
        Track track = trackWithId(10L, "t1", "Best Song", "Candidate Artist");
        PlaylistPreview preview = existingPreviewWith(track, candidate("Candidate Artist"));
        when(playlistPreviewRepository.findByIdAndUser(100L, user)).thenReturn(Optional.of(preview));
        when(trackRepository.findAllById(any())).thenReturn(List.of(track));
        when(spotifyApiClient.createPlaylist(any(), any(), any()))
            .thenReturn(new SpotifyPlaylistCreated("spotify-playlist-1", "AI Playlist", "snap1"));
        when(spotifyApiClient.addTracksToPlaylist(any(), any(), any())).thenReturn("snap2");
        when(playlistRepository.save(any())).thenAnswer(inv -> {
            Playlist p = inv.getArgument(0);
            p.setId(5L);
            return p;
        });
        // Simulates a concurrent regenerate-track already having deleted/changed this preview.
        org.mockito.Mockito.doThrow(new OptimisticLockingFailureException("stale"))
            .when(playlistPreviewRepository).delete(preview);

        assertThatThrownBy(() -> service.saveToSpotify(user, 100L))
            .isInstanceOf(ApiException.class)
            .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(org.springframework.http.HttpStatus.CONFLICT));
    }

    /** Builds a persisted-looking PlaylistPreview with one track entry per (track, candidate) pair, id=100. */
    private PlaylistPreview existingPreviewWith(Object... trackCandidatePairs) {
        ObjectMapper mapper = new ObjectMapper();
        java.util.List<java.util.Map<String, Object>> entries = new java.util.ArrayList<>();
        for (int i = 0; i < trackCandidatePairs.length; i += 2) {
            Track track = (Track) trackCandidatePairs[i];
            RankedCandidateDto candidate = (RankedCandidateDto) trackCandidatePairs[i + 1];
            java.util.Map<String, Object> entry = new java.util.LinkedHashMap<>();
            entry.put("trackId", track.getId());
            entry.put("recommendationScore", candidate.recommendation_score());
            entry.put("similarityScore", candidate.content_similarity());
            entry.put("tasteMatch", candidate.taste_match());
            entry.put("noveltyScore", candidate.novelty_score());
            entry.put("popularityScore", candidate.popularity_score());
            entry.put("confidenceScore", candidate.confidence_score());
            entry.put("matchedSeedArtist", candidate.matched_seed_artist());
            entry.put("matchedTags", candidate.matched_tags());
            entries.add(entry);
        }
        try {
            PlaylistPreview preview = new PlaylistPreview(
                user, "something", mapper.writeValueAsString(parsedPreferences()), mapper.writeValueAsString(entries));
            preview.setId(100L);
            return preview;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
