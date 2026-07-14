package com.aimusicdiscovery.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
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
import com.aimusicdiscovery.backend.entity.RecommendationFeedback;
import com.aimusicdiscovery.backend.entity.RecommendationWeights;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.recommendation.RecommendationServiceClient;
import com.aimusicdiscovery.backend.recommendation.dto.RankRequest;
import com.aimusicdiscovery.backend.recommendation.dto.RankResponse;
import com.aimusicdiscovery.backend.recommendation.dto.RankedCandidateDto;
import com.aimusicdiscovery.backend.repository.RecommendationFeedbackRepository;
import com.aimusicdiscovery.backend.repository.RecommendationRepository;
import com.aimusicdiscovery.backend.repository.RecommendationWeightsRepository;
import com.aimusicdiscovery.backend.spotify.SpotifyApiClient;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyTrack;
import com.aimusicdiscovery.backend.web.error.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;

class RecommendationServiceTest {

    private SpotifyIngestionService ingestionService;
    private SpotifyTokenService spotifyTokenService;
    private SpotifyApiClient spotifyApiClient;
    private RecommendationServiceClient recommendationServiceClient;
    private RecommendationWeightsRepository weightsRepository;
    private RecommendationRepository recommendationRepository;
    private RecommendationFeedbackRepository recommendationFeedbackRepository;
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
        recommendationFeedbackRepository = mock(RecommendationFeedbackRepository.class);
        service = new RecommendationService(
            ingestionService, spotifyTokenService, spotifyApiClient, recommendationServiceClient,
            new ExplanationValidator(), weightsRepository, recommendationRepository,
            recommendationFeedbackRepository, new ObjectMapper());

        user = new User("spotify-user-1");
        user.setId(1L);

        when(spotifyTokenService.getValidAccessToken(user)).thenReturn("token");
        when(weightsRepository.findByUser(user)).thenReturn(Optional.empty());
        when(weightsRepository.findByUserIsNull()).thenReturn(Optional.of(defaultWeights()));
        when(recommendationRepository.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));
        when(recommendationServiceClient.generateExplanation(any())).thenReturn(Optional.empty());
        when(recommendationFeedbackRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(weightsRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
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

    private Recommendation ownedRecommendation(Long id) {
        Track track = new Track("t1", "Song", "Artist");
        Recommendation rec = new Recommendation(user, track, Recommendation.Context.GENERAL);
        rec.setId(id);
        return rec;
    }

    @Test
    void submitFeedback_unknownRecommendation_throwsNotFound() {
        when(recommendationRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.submitFeedback(user, 99L, "like"))
            .isInstanceOf(ApiException.class);
    }

    @Test
    void submitFeedback_recommendationOwnedByAnotherUser_throwsNotFound() {
        User otherUser = new User("someone-else");
        otherUser.setId(2L);
        Recommendation rec = new Recommendation(otherUser, new Track("t1", "Song", "Artist"), Recommendation.Context.GENERAL);
        rec.setId(5L);
        when(recommendationRepository.findById(5L)).thenReturn(Optional.of(rec));

        assertThatThrownBy(() -> service.submitFeedback(user, 5L, "like"))
            .isInstanceOf(ApiException.class);
    }

    @Test
    void submitFeedback_invalidFeedbackType_throwsValidationError() {
        when(recommendationRepository.findById(5L)).thenReturn(Optional.of(ownedRecommendation(5L)));

        assertThatThrownBy(() -> service.submitFeedback(user, 5L, "not_a_real_type"))
            .isInstanceOf(ApiException.class);
    }

    @Test
    void submitFeedback_persistsTheFeedbackEventRegardlessOfType() {
        when(recommendationRepository.findById(5L)).thenReturn(Optional.of(ownedRecommendation(5L)));

        service.submitFeedback(user, 5L, "less_of_genre");

        ArgumentCaptor<RecommendationFeedback> captor = ArgumentCaptor.forClass(RecommendationFeedback.class);
        verify(recommendationFeedbackRepository).save(captor.capture());
        assertThat(captor.getValue().getFeedbackType()).isEqualTo("less_of_genre");
        assertThat(captor.getValue().getUser()).isEqualTo(user);
    }

    @Test
    void submitFeedback_lessOfGenre_recordsFeedbackButNeverTouchesWeights() {
        when(recommendationRepository.findById(5L)).thenReturn(Optional.of(ownedRecommendation(5L)));

        service.submitFeedback(user, 5L, "less_of_genre");

        verify(weightsRepository, never()).save(any());
    }

    @Test
    void submitFeedback_like_createsPerUserRowClonedFromGlobalDefaultAndIncreasesSimilarityAndTaste() {
        when(recommendationRepository.findById(5L)).thenReturn(Optional.of(ownedRecommendation(5L)));

        service.submitFeedback(user, 5L, "like");

        ArgumentCaptor<RecommendationWeights> captor = ArgumentCaptor.forClass(RecommendationWeights.class);
        verify(weightsRepository).save(captor.capture());
        RecommendationWeights saved = captor.getValue();
        assertThat(saved.getUser()).isEqualTo(user);
        // Defaults 0.35/0.30/0.15/0.10 (total 0.90). Raw deltas: sim+0.01,
        // taste+0.01 -> raw total 0.92, renormalized back to 0.90 by scaling
        // every one of the 4 weights (including untouched ones) by 0.90/0.92.
        assertThat(saved.getSimilarityWeight()).isCloseTo(0.3521739130, within(0.0000001));
        assertThat(saved.getTasteWeight()).isCloseTo(0.3032608696, within(0.0000001));
        assertThat(saved.getDiscoveryWeight()).isCloseTo(0.1467391304, within(0.0000001));
        assertThat(saved.getPopularityWeight()).isCloseTo(0.0978260870, within(0.0000001));
        // Total preserved (0.90), not forced to 1.0.
        assertThat(saved.getSimilarityWeight() + saved.getTasteWeight()
            + saved.getDiscoveryWeight() + saved.getPopularityWeight()).isCloseTo(0.90, within(0.0001));
        // repetitionWeight is untouched by feedback and carried over from the clone.
        assertThat(saved.getRepetitionWeight()).isEqualTo(0.10);
    }

    @Test
    void submitFeedback_moreLikeThis_hasTheSameEffectAsLike() {
        when(recommendationRepository.findById(5L)).thenReturn(Optional.of(ownedRecommendation(5L)));

        service.submitFeedback(user, 5L, "more_like_this");

        ArgumentCaptor<RecommendationWeights> captor = ArgumentCaptor.forClass(RecommendationWeights.class);
        verify(weightsRepository).save(captor.capture());
        assertThat(captor.getValue().getSimilarityWeight()).isCloseTo(0.3521739130, within(0.0000001));
        assertThat(captor.getValue().getTasteWeight()).isCloseTo(0.3032608696, within(0.0000001));
    }

    @Test
    void submitFeedback_dislike_decreasesSimilarityAndTaste() {
        when(recommendationRepository.findById(5L)).thenReturn(Optional.of(ownedRecommendation(5L)));

        service.submitFeedback(user, 5L, "dislike");

        ArgumentCaptor<RecommendationWeights> captor = ArgumentCaptor.forClass(RecommendationWeights.class);
        verify(weightsRepository).save(captor.capture());
        // Raw: sim-0.01=0.34, taste-0.01=0.29 -> raw total 0.88, scaled by 0.90/0.88.
        assertThat(captor.getValue().getSimilarityWeight()).isCloseTo(0.3477272727, within(0.0000001));
        assertThat(captor.getValue().getTasteWeight()).isCloseTo(0.2965909091, within(0.0000001));
    }

    @Test
    void submitFeedback_alreadyKnow_increasesDiscoveryWeight() {
        when(recommendationRepository.findById(5L)).thenReturn(Optional.of(ownedRecommendation(5L)));

        service.submitFeedback(user, 5L, "already_know");

        ArgumentCaptor<RecommendationWeights> captor = ArgumentCaptor.forClass(RecommendationWeights.class);
        verify(weightsRepository).save(captor.capture());
        // Raw: discovery+0.02=0.17 -> raw total 0.92, scaled by 0.90/0.92.
        assertThat(captor.getValue().getDiscoveryWeight()).isCloseTo(0.1663043478, within(0.0000001));
    }

    @Test
    void submitFeedback_tooSimilar_hasTheSameEffectAsAlreadyKnow() {
        when(recommendationRepository.findById(5L)).thenReturn(Optional.of(ownedRecommendation(5L)));

        service.submitFeedback(user, 5L, "too_similar");

        ArgumentCaptor<RecommendationWeights> captor = ArgumentCaptor.forClass(RecommendationWeights.class);
        verify(weightsRepository).save(captor.capture());
        assertThat(captor.getValue().getDiscoveryWeight()).isCloseTo(0.1663043478, within(0.0000001));
    }

    @Test
    void submitFeedback_tooUnfamiliar_decreasesDiscoveryWeight() {
        when(recommendationRepository.findById(5L)).thenReturn(Optional.of(ownedRecommendation(5L)));

        service.submitFeedback(user, 5L, "too_unfamiliar");

        ArgumentCaptor<RecommendationWeights> captor = ArgumentCaptor.forClass(RecommendationWeights.class);
        verify(weightsRepository).save(captor.capture());
        // Raw: discovery-0.02=0.13 -> raw total 0.88, scaled by 0.90/0.88.
        assertThat(captor.getValue().getDiscoveryWeight()).isCloseTo(0.1329545455, within(0.0000001));
    }

    @Test
    void submitFeedback_secondFeedbackAdjustsTheExistingPerUserRowInsteadOfCloningAgain() {
        RecommendationWeights existing = new RecommendationWeights();
        existing.setUser(user);
        existing.setSimilarityWeight(0.40);
        existing.setTasteWeight(0.30);
        existing.setDiscoveryWeight(0.15);
        existing.setPopularityWeight(0.10);
        existing.setRepetitionWeight(0.10);
        when(weightsRepository.findByUser(user)).thenReturn(Optional.of(existing));
        when(recommendationRepository.findById(5L)).thenReturn(Optional.of(ownedRecommendation(5L)));

        service.submitFeedback(user, 5L, "like");

        ArgumentCaptor<RecommendationWeights> captor = ArgumentCaptor.forClass(RecommendationWeights.class);
        verify(weightsRepository).save(captor.capture());
        // existing total 0.95; raw sim+0.01=0.41 -> raw total 0.97, scaled by 0.95/0.97.
        assertThat(captor.getValue().getSimilarityWeight()).isCloseTo(0.4015463918, within(0.0000001));
        // Never queries findByUserIsNull for this path - only the first-ever feedback needs the clone.
        verify(weightsRepository, never()).findByUserIsNull();
    }

    @Test
    void submitFeedback_repeatedLikesClampSimilarityWeightAtTheMaximum() {
        RecommendationWeights nearMax = new RecommendationWeights();
        nearMax.setUser(user);
        nearMax.setSimilarityWeight(0.599);
        nearMax.setTasteWeight(0.20);
        nearMax.setDiscoveryWeight(0.10);
        nearMax.setPopularityWeight(0.10);
        nearMax.setRepetitionWeight(0.10);
        when(weightsRepository.findByUser(user)).thenReturn(Optional.of(nearMax));
        when(recommendationRepository.findById(5L)).thenReturn(Optional.of(ownedRecommendation(5L)));

        service.submitFeedback(user, 5L, "like");

        ArgumentCaptor<RecommendationWeights> captor = ArgumentCaptor.forClass(RecommendationWeights.class);
        verify(weightsRepository).save(captor.capture());
        // similarityWeight would exceed MAX_WEIGHT (0.60) pre-renormalization,
        // so it's clamped there before the proportional renormalization step.
        // Post-renormalization it can dip slightly below 0.60 as the total is
        // redistributed, but must never exceed it.
        assertThat(captor.getValue().getSimilarityWeight()).isLessThanOrEqualTo(0.60);
    }
}
