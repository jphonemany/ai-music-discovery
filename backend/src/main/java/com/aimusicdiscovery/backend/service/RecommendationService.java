package com.aimusicdiscovery.backend.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.aimusicdiscovery.backend.entity.Artist;
import com.aimusicdiscovery.backend.entity.Recommendation;
import com.aimusicdiscovery.backend.entity.RecommendationWeights;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.recommendation.RecommendationServiceClient;
import com.aimusicdiscovery.backend.recommendation.dto.ExplanationRequestDto;
import com.aimusicdiscovery.backend.recommendation.dto.RankRequest;
import com.aimusicdiscovery.backend.recommendation.dto.RankResponse;
import com.aimusicdiscovery.backend.recommendation.dto.RankedCandidateDto;
import com.aimusicdiscovery.backend.recommendation.dto.SeedArtistDto;
import com.aimusicdiscovery.backend.recommendation.dto.WeightsDto;
import com.aimusicdiscovery.backend.repository.RecommendationRepository;
import com.aimusicdiscovery.backend.repository.RecommendationWeightsRepository;
import com.aimusicdiscovery.backend.spotify.SpotifyApiClient;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Orchestrates §2-3 of recommendation-design.md: the backend owns Spotify
 * data (seed artists, track resolution, persistence) and never sends a
 * Spotify token to the Python service; the Python service owns Last.fm/
 * embeddings/scoring and returns artist-level ranked candidates only.
 */
@Service
public class RecommendationService {

    private static final Logger log = LoggerFactory.getLogger(RecommendationService.class);

    // Medium-term is the same signal TasteAnalysisService uses (Stage 5) - kept
    // consistent rather than introducing a second notion of "the" top artists.
    private static final String TIME_RANGE = "medium_term";
    private static final int DEFAULT_LIMIT = 20;

    private final SpotifyIngestionService ingestionService;
    private final SpotifyTokenService spotifyTokenService;
    private final SpotifyApiClient spotifyApiClient;
    private final RecommendationServiceClient recommendationServiceClient;
    private final ExplanationValidator explanationValidator;
    private final RecommendationWeightsRepository weightsRepository;
    private final RecommendationRepository recommendationRepository;
    private final ObjectMapper objectMapper;

    public RecommendationService(
        SpotifyIngestionService ingestionService,
        SpotifyTokenService spotifyTokenService,
        SpotifyApiClient spotifyApiClient,
        RecommendationServiceClient recommendationServiceClient,
        ExplanationValidator explanationValidator,
        RecommendationWeightsRepository weightsRepository,
        RecommendationRepository recommendationRepository,
        ObjectMapper objectMapper
    ) {
        this.ingestionService = ingestionService;
        this.spotifyTokenService = spotifyTokenService;
        this.spotifyApiClient = spotifyApiClient;
        this.recommendationServiceClient = recommendationServiceClient;
        this.explanationValidator = explanationValidator;
        this.weightsRepository = weightsRepository;
        this.recommendationRepository = recommendationRepository;
        this.objectMapper = objectMapper;
    }

    /** GET /api/recommendations: the persisted feed, most recent generation first. */
    public List<Recommendation> getFeed(User user) {
        return recommendationRepository.findByUserOrderByGeneratedAtDesc(user);
    }

    /** POST /api/recommendations/generate: runs a fresh candidate-generation + scoring pass and persists the results. */
    @Transactional
    public List<Recommendation> generate(User user) {
        List<Artist> topArtists = ingestionService.syncTopArtists(user, TIME_RANGE);
        if (topArtists.isEmpty()) {
            log.info("No top artists available for user {} (medium_term) - nothing to seed recommendations from", user.getId());
            return List.of();
        }

        List<SeedArtistDto> seedArtists = new ArrayList<>();
        List<String> knownArtistNames = new ArrayList<>();
        for (int i = 0; i < topArtists.size(); i++) {
            Artist artist = topArtists.get(i);
            seedArtists.add(new SeedArtistDto(artist.getName(), artist.getSpotifyArtistId(), i + 1));
            knownArtistNames.add(artist.getName());
        }

        WeightsDto weights = WeightsDto.from(currentWeights(user));
        RankRequest request = new RankRequest(seedArtists, knownArtistNames, weights, DEFAULT_LIMIT, null);
        RankResponse response = recommendationServiceClient.rank(request);

        String accessToken = spotifyTokenService.getValidAccessToken(user);
        List<Recommendation> recommendations = new ArrayList<>();
        for (RankedCandidateDto candidate : response.candidates()) {
            spotifyApiClient.searchTrackByArtist(accessToken, candidate.artist_name())
                .map(ingestionService::upsertTrack)
                .ifPresentOrElse(
                    track -> recommendations.add(toRecommendation(user, track, candidate, knownArtistNames)),
                    () -> log.info("Spotify search returned no track for recommended artist '{}' - skipping candidate",
                        candidate.artist_name()));
        }
        return recommendationRepository.saveAll(recommendations);
    }

    private RecommendationWeights currentWeights(User user) {
        return weightsRepository.findByUser(user)
            .or(weightsRepository::findByUserIsNull)
            .orElseThrow(() -> new IllegalStateException(
                "No recommendation_weights row configured - V4__recommendations.sql should have inserted a default"));
    }

    private Recommendation toRecommendation(User user, Track track, RankedCandidateDto candidate, List<String> knownArtistNames) {
        Recommendation recommendation = new Recommendation(user, track, Recommendation.Context.GENERAL);
        recommendation.setRecommendationScore(candidate.recommendation_score());
        recommendation.setSimilarityScore(candidate.content_similarity());
        recommendation.setNoveltyScore(candidate.novelty_score());
        recommendation.setPopularityScore(candidate.popularity_score());
        recommendation.setRepetitionPenalty(candidate.repetition_penalty());
        recommendation.setConfidenceScore(candidate.confidence_score());
        recommendation.setEvidenceJson(serializeEvidence(candidate));
        recommendation.setExplanation(resolveExplanation(candidate, knownArtistNames));
        return recommendation;
    }

    // recommendation-design.md §4: Ollama gets only the evidence, never the
    // full candidate pool; the backend then validates its output against the
    // user's known artists before trusting it, falling back to a deterministic
    // template built from the same evidence when Ollama is unavailable or its
    // output fails validation. Either way the app never blocks on the LLM.
    private String resolveExplanation(RankedCandidateDto candidate, List<String> knownArtistNames) {
        ExplanationRequestDto request = new ExplanationRequestDto(
            candidate.artist_name(), candidate.matched_seed_artist(), candidate.matched_tags(), candidate.novelty_score());
        Optional<String> generated = recommendationServiceClient.generateExplanation(request);
        if (generated.isPresent()
            && explanationValidator.isSafe(generated.get(), candidate.matched_seed_artist(), knownArtistNames)) {
            return generated.get();
        }
        return templateExplanation(candidate);
    }

    private String templateExplanation(RankedCandidateDto candidate) {
        String tags = candidate.matched_tags().isEmpty()
            ? "similar characteristics"
            : String.join(", ", candidate.matched_tags());
        return String.format(
            "Recommended because you listen to %s, and this track shares %s with a novelty score of %.2f.",
            candidate.matched_seed_artist(), tags, candidate.novelty_score());
    }

    // evidence_json is the single source of truth for explanation generation
    // (recommendation-design.md §4) - taste_match has no dedicated column, only
    // similarity/novelty/popularity do, so it's captured here instead.
    private String serializeEvidence(RankedCandidateDto candidate) {
        try {
            return objectMapper.writeValueAsString(new RecommendationEvidence(
                candidate.matched_seed_artist(), candidate.matched_tags(), candidate.hop_distance(),
                candidate.content_similarity(), candidate.taste_match(), candidate.novelty_score(),
                candidate.popularity_score()));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize recommendation evidence", e);
        }
    }

    private record RecommendationEvidence(
        String matchedSeedArtist,
        List<String> matchedTags,
        int hopDistance,
        double contentSimilarity,
        double tasteMatch,
        double noveltyScore,
        double popularityScore
    ) {
    }
}
