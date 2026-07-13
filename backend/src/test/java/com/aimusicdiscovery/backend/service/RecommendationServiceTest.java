package com.aimusicdiscovery.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.aimusicdiscovery.backend.entity.Artist;
import com.aimusicdiscovery.backend.entity.Recommendation;
import com.aimusicdiscovery.backend.entity.RecommendationWeights;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.recommendation.RecommendationServiceClient;
import com.aimusicdiscovery.backend.recommendation.dto.RankRequest;
import com.aimusicdiscovery.backend.recommendation.dto.RankResponse;
import com.aimusicdiscovery.backend.recommendation.dto.RankedCandidateDto;
import com.aimusicdiscovery.backend.repository.RecommendationRepository;
import com.aimusicdiscovery.backend.repository.RecommendationWeightsRepository;
import com.aimusicdiscovery.backend.spotify.SpotifyApiClient;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyTrack;
import com.fasterxml.jackson.databind.ObjectMapper;

class RecommendationServiceTest {

    private SpotifyIngestionService ingestionService;
    private SpotifyTokenService spotifyTokenService;
    private SpotifyApiClient spotifyApiClient;
    private RecommendationServiceClient recommendationServiceClient;
    private RecommendationWeightsRepository weightsRepository;
    private RecommendationRepository recommendationRepository;
    private RecommendationService service;
    private User user;

    @BeforeEach
    void setUp() {
        ingestionService = mock(SpotifyIngestionService.class);
        spotifyTokenService = mock(SpotifyTokenService.class);
        spotifyApiClient = mock(SpotifyApiClient.class);
        recommendationServiceClient = mock(RecommendationServiceClient.class);
        weightsRepository = mock(RecommendationWeightsRepository.class);
        recommendationRepository = mock(RecommendationRepository.class);
        service = new RecommendationService(
            ingestionService, spotifyTokenService, spotifyApiClient, recommendationServiceClient,
            new ExplanationValidator(), weightsRepository, recommendationRepository, new ObjectMapper());

        user = new User("spotify-user-1");
        user.setId(1L);

        when(spotifyTokenService.getValidAccessToken(user)).thenReturn("token");
        when(weightsRepository.findByUser(user)).thenReturn(Optional.empty());
        when(weightsRepository.findByUserIsNull()).thenReturn(Optional.of(defaultWeights()));
        when(recommendationRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        when(recommendationServiceClient.generateExplanation(any())).thenReturn(Optional.empty());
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

    private Artist artist(String spotifyId, String name) {
        return new Artist(spotifyId, name);
    }

    private RankedCandidateDto candidate(String artistName) {
        return new RankedCandidateDto(
            artistName, "Seed One", List.of("j-pop", "rock"), 1,
            0.8, 0.6, 0.5, 0.7, 0.0, 0.72, 0.9);
    }

    @Test
    void generate_noTopArtists_returnsEmptyAndNeverCallsRankingService() {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of());

        List<Recommendation> result = service.generate(user);

        assertThat(result).isEmpty();
        verify(recommendationServiceClient, never()).rank(any());
    }

    @Test
    void generate_buildsSeedArtistsInRankOrderWithDefaultWeights() {
        when(ingestionService.syncTopArtists(user, "medium_term"))
            .thenReturn(List.of(artist("a1", "Rank One"), artist("a2", "Rank Two")));
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of()));

        service.generate(user);

        ArgumentCaptor<RankRequest> captor = ArgumentCaptor.forClass(RankRequest.class);
        verify(recommendationServiceClient).rank(captor.capture());
        RankRequest sent = captor.getValue();

        assertThat(sent.seed_artists()).extracting("name").containsExactly("Rank One", "Rank Two");
        assertThat(sent.seed_artists()).extracting("rank").containsExactly(1, 2);
        assertThat(sent.known_artist_names()).containsExactly("Rank One", "Rank Two");
        assertThat(sent.weights().similarity_weight()).isEqualTo(0.35);
        assertThat(sent.weights().taste_weight()).isEqualTo(0.30);
    }

    @Test
    void generate_perUserWeightsOverrideGlobalDefault() {
        RecommendationWeights perUser = new RecommendationWeights();
        perUser.setSimilarityWeight(0.5);
        perUser.setTasteWeight(0.2);
        perUser.setDiscoveryWeight(0.1);
        perUser.setPopularityWeight(0.1);
        perUser.setRepetitionWeight(0.1);
        when(weightsRepository.findByUser(user)).thenReturn(Optional.of(perUser));
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of(artist("a1", "Rank One")));
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of()));

        service.generate(user);

        ArgumentCaptor<RankRequest> captor = ArgumentCaptor.forClass(RankRequest.class);
        verify(recommendationServiceClient).rank(captor.capture());
        assertThat(captor.getValue().weights().similarity_weight()).isEqualTo(0.5);
    }

    @Test
    void generate_resolvesCandidateToSpotifyTrackAndPersistsScores() {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of(artist("a1", "Seed One")));
        RankedCandidateDto candidate = candidate("Candidate Artist");
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of(candidate)));

        SpotifyTrack spotifyTrack = new SpotifyTrack("t1", "Best Song", List.of(), null, 50, 200000, false, null, null);
        when(spotifyApiClient.searchTrackByArtist("token", "Candidate Artist")).thenReturn(Optional.of(spotifyTrack));
        Track track = new Track("t1", "Best Song", "Candidate Artist");
        when(ingestionService.upsertTrack(spotifyTrack)).thenReturn(track);

        List<Recommendation> result = service.generate(user);

        assertThat(result).hasSize(1);
        Recommendation saved = result.get(0);
        assertThat(saved.getTrack()).isEqualTo(track);
        assertThat(saved.getRecommendationScore()).isEqualTo(0.72);
        assertThat(saved.getSimilarityScore()).isEqualTo(0.8);
        assertThat(saved.getNoveltyScore()).isEqualTo(0.5);
        assertThat(saved.getPopularityScore()).isEqualTo(0.7);
        assertThat(saved.getConfidenceScore()).isEqualTo(0.9);
        assertThat(saved.getContext()).isEqualTo("general");
        assertThat(saved.getEvidenceJson()).contains("\"tasteMatch\":0.6").contains("Seed One").contains("j-pop");
        assertThat(saved.getExplanation())
            .isEqualTo("Recommended because you listen to Seed One, and this track shares j-pop, rock with a novelty score of 0.50.");
    }

    @Test
    void generate_usesOllamaExplanationWhenAvailableAndSafe() {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of(artist("a1", "Seed One")));
        RankedCandidateDto candidate = candidate("Candidate Artist");
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of(candidate)));
        SpotifyTrack spotifyTrack = new SpotifyTrack("t1", "Best Song", List.of(), null, 50, 200000, false, null, null);
        when(spotifyApiClient.searchTrackByArtist("token", "Candidate Artist")).thenReturn(Optional.of(spotifyTrack));
        when(ingestionService.upsertTrack(spotifyTrack)).thenReturn(new Track("t1", "Best Song", "Candidate Artist"));
        when(recommendationServiceClient.generateExplanation(any()))
            .thenReturn(Optional.of("Because you like Seed One, Candidate Artist has a similar sound."));

        List<Recommendation> result = service.generate(user);

        assertThat(result.get(0).getExplanation()).isEqualTo("Because you like Seed One, Candidate Artist has a similar sound.");
    }

    @Test
    void generate_fallsBackToTemplateWhenOllamaExplanationMentionsAnUnrelatedKnownArtist() {
        when(ingestionService.syncTopArtists(user, "medium_term"))
            .thenReturn(List.of(artist("a1", "Seed One"), artist("a2", "Other Known Artist")));
        RankedCandidateDto candidate = candidate("Candidate Artist");
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of(candidate)));
        SpotifyTrack spotifyTrack = new SpotifyTrack("t1", "Best Song", List.of(), null, 50, 200000, false, null, null);
        when(spotifyApiClient.searchTrackByArtist("token", "Candidate Artist")).thenReturn(Optional.of(spotifyTrack));
        when(ingestionService.upsertTrack(spotifyTrack)).thenReturn(new Track("t1", "Best Song", "Candidate Artist"));
        // Hallucinated: mentions a different known artist that wasn't the actual match for this candidate.
        when(recommendationServiceClient.generateExplanation(any()))
            .thenReturn(Optional.of("Because you like Other Known Artist, Candidate Artist has a similar sound."));

        List<Recommendation> result = service.generate(user);

        assertThat(result.get(0).getExplanation())
            .isEqualTo("Recommended because you listen to Seed One, and this track shares j-pop, rock with a novelty score of 0.50.");
    }

    @Test
    void generate_skipsCandidateWhenSpotifySearchFindsNoTrack() {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of(artist("a1", "Seed One")));
        when(recommendationServiceClient.rank(any())).thenReturn(new RankResponse(List.of(candidate("Ghost Artist"))));
        when(spotifyApiClient.searchTrackByArtist(anyString(), eq("Ghost Artist"))).thenReturn(Optional.empty());

        List<Recommendation> result = service.generate(user);

        assertThat(result).isEmpty();
        verify(ingestionService, never()).upsertTrack(any());
    }

    @Test
    void getFeed_delegatesToRepositoryOrderedByGeneratedAtDesc() {
        Recommendation rec = mock(Recommendation.class);
        when(recommendationRepository.findByUserOrderByGeneratedAtDesc(user)).thenReturn(List.of(rec));

        List<Recommendation> feed = service.getFeed(user);

        assertThat(feed).containsExactly(rec);
    }
}
