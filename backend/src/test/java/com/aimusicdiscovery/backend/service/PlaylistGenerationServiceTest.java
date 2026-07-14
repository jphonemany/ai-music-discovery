package com.aimusicdiscovery.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.aimusicdiscovery.backend.dto.PlaylistControlsDto;
import com.aimusicdiscovery.backend.dto.PlaylistPreviewDto;
import com.aimusicdiscovery.backend.entity.Artist;
import com.aimusicdiscovery.backend.entity.RecommendationWeights;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.recommendation.RecommendationServiceClient;
import com.aimusicdiscovery.backend.recommendation.dto.PlaylistPreferencesDto;
import com.aimusicdiscovery.backend.recommendation.dto.RankRequest;
import com.aimusicdiscovery.backend.recommendation.dto.RankResponse;
import com.aimusicdiscovery.backend.recommendation.dto.RankedCandidateDto;
import com.aimusicdiscovery.backend.repository.RecommendationWeightsRepository;
import com.aimusicdiscovery.backend.spotify.SpotifyApiClient;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyTrack;

class PlaylistGenerationServiceTest {

    private SpotifyIngestionService ingestionService;
    private SpotifyTokenService spotifyTokenService;
    private SpotifyApiClient spotifyApiClient;
    private RecommendationServiceClient recommendationServiceClient;
    private RecommendationWeightsRepository weightsRepository;
    private PlaylistGenerationService service;
    private User user;

    @BeforeEach
    void setUp() {
        ingestionService = mock(SpotifyIngestionService.class);
        spotifyTokenService = mock(SpotifyTokenService.class);
        spotifyApiClient = mock(SpotifyApiClient.class);
        recommendationServiceClient = mock(RecommendationServiceClient.class);
        weightsRepository = mock(RecommendationWeightsRepository.class);
        service = new PlaylistGenerationService(
            ingestionService, spotifyTokenService, spotifyApiClient, recommendationServiceClient, weightsRepository);

        user = new User("spotify-user-1");
        user.setId(1L);

        when(spotifyTokenService.getValidAccessToken(user)).thenReturn("token");
        when(weightsRepository.findByUser(user)).thenReturn(Optional.empty());
        when(weightsRepository.findByUserIsNull()).thenReturn(Optional.of(defaultWeights()));
        when(recommendationServiceClient.parsePrompt(anyString())).thenReturn(parsedPreferences());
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

    @Test
    void generatePreview_noTopArtists_stillParsesPromptButReturnsEmptyTrackList() {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of());

        PlaylistPreviewDto preview = service.generatePreview(user, "something chill", null);

        assertThat(preview.tracks()).isEmpty();
        assertThat(preview.prompt()).isEqualTo("something chill");
        assertThat(preview.parsedPreferences().mood()).isEqualTo("happy");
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
    void generatePreview_resolvesCandidatesToSpotifyTracks() {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of(artist("a1", "Seed One")));
        RankedCandidateDto candidate = candidate("Candidate Artist");
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of(candidate)));
        SpotifyTrack spotifyTrack = new SpotifyTrack("t1", "Best Song", List.of(), null, 50, 200000, false, null, null);
        when(spotifyApiClient.searchTrackByArtist("token", "Candidate Artist")).thenReturn(Optional.of(spotifyTrack));
        Track track = new Track("t1", "Best Song", "Candidate Artist");
        when(ingestionService.upsertTrack(spotifyTrack)).thenReturn(track);

        PlaylistPreviewDto preview = service.generatePreview(user, "something", null);

        assertThat(preview.tracks()).hasSize(1);
        assertThat(preview.tracks().get(0).track().title()).isEqualTo("Best Song");
        assertThat(preview.tracks().get(0).recommendationScore()).isEqualTo(0.72);
        assertThat(preview.tracks().get(0).matchedSeedArtist()).isEqualTo("Seed One");
    }

    @Test
    void generatePreview_skipsCandidateWhenSpotifySearchFindsNoTrack() {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of(artist("a1", "Seed One")));
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of(candidate("Ghost Artist"))));
        when(spotifyApiClient.searchTrackByArtist(anyString(), eq("Ghost Artist"))).thenReturn(Optional.empty());

        PlaylistPreviewDto preview = service.generatePreview(user, "something", null);

        assertThat(preview.tracks()).isEmpty();
    }
}
