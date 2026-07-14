package com.aimusicdiscovery.backend.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.aimusicdiscovery.backend.entity.Artist;
import com.aimusicdiscovery.backend.entity.Recommendation;
import com.aimusicdiscovery.backend.entity.RecommendationFeedback;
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
import com.aimusicdiscovery.backend.repository.RecommendationFeedbackRepository;
import com.aimusicdiscovery.backend.repository.RecommendationRepository;
import com.aimusicdiscovery.backend.repository.RecommendationWeightsRepository;
import com.aimusicdiscovery.backend.spotify.SpotifyApiClient;
import com.aimusicdiscovery.backend.web.error.ApiException;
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

    // Feedback -> weight adjustment (recommendation-design.md §10).
    private static final double FEEDBACK_STEP = 0.02;
    private static final double MIN_WEIGHT = 0.05;
    private static final double MAX_WEIGHT = 0.60;

    private final SpotifyIngestionService ingestionService;
    private final SpotifyTokenService spotifyTokenService;
    private final SpotifyApiClient spotifyApiClient;
    private final RecommendationServiceClient recommendationServiceClient;
    private final ExplanationValidator explanationValidator;
    private final RecommendationWeightsRepository weightsRepository;
    private final RecommendationRepository recommendationRepository;
    private final RecommendationFeedbackRepository recommendationFeedbackRepository;
    private final ObjectMapper objectMapper;

    public RecommendationService(
        SpotifyIngestionService ingestionService,
        SpotifyTokenService spotifyTokenService,
        SpotifyApiClient spotifyApiClient,
        RecommendationServiceClient recommendationServiceClient,
        ExplanationValidator explanationValidator,
        RecommendationWeightsRepository weightsRepository,
        RecommendationRepository recommendationRepository,
        RecommendationFeedbackRepository recommendationFeedbackRepository,
        ObjectMapper objectMapper
    ) {
        this.ingestionService = ingestionService;
        this.spotifyTokenService = spotifyTokenService;
        this.spotifyApiClient = spotifyApiClient;
        this.recommendationServiceClient = recommendationServiceClient;
        this.explanationValidator = explanationValidator;
        this.weightsRepository = weightsRepository;
        this.recommendationRepository = recommendationRepository;
        this.recommendationFeedbackRepository = recommendationFeedbackRepository;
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

    /**
     * POST /api/recommendations/{id}/feedback (FR-11, recommendation-design.md
     * §10). Persists the raw feedback event unconditionally, then nudges the
     * user's own weights - creating their per-user row (cloned from the
     * current global default) on their first-ever feedback, since no code
     * path creates one before this.
     */
    @Transactional
    public void submitFeedback(User user, Long recommendationId, String feedbackTypeRaw) {
        RecommendationFeedback.FeedbackType feedbackType = parseFeedbackType(feedbackTypeRaw);
        Recommendation recommendation = recommendationRepository.findById(recommendationId)
            .filter(r -> r.getUser().getId().equals(user.getId()))
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Recommendation not found."));

        recommendationFeedbackRepository.save(new RecommendationFeedback(recommendation, user, feedbackType));
        applyFeedbackToWeights(user, feedbackType);
    }

    private RecommendationFeedback.FeedbackType parseFeedbackType(String raw) {
        try {
            return RecommendationFeedback.FeedbackType.valueOf(raw.toUpperCase());
        } catch (Exception e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "feedbackType must be one of: like, dislike, already_know, too_similar, too_unfamiliar, "
                    + "more_like_this, less_of_genre");
        }
    }

    /**
     * Applies a small, fixed delta to whichever of the four additive weights
     * (similarity/taste/discovery/popularity) the feedback type maps to, then
     * clamps each to [MIN_WEIGHT, MAX_WEIGHT] and renormalizes them back to
     * their pre-adjustment total (not a hardcoded 1.0 - the actual seeded
     * defaults sum to 0.90, not 1.0 despite the doc's older claim otherwise,
     * and preserving whatever the real total is avoids silently "fixing" that
     * unrelated drift as a side effect of a feedback click). `repetitionWeight`
     * is untouched: none of these seven feedback types map to within-batch
     * artist repetition. `less_of_genre` applies no delta at all - it's a
     * candidate-*filtering* signal (FR-11's other half, not yet built), and
     * none of the five scalar weights represent "genre", so fabricating a
     * weight change for it would be exactly the kind of fake precision this
     * project avoids elsewhere.
     */
    private void applyFeedbackToWeights(User user, RecommendationFeedback.FeedbackType feedbackType) {
        double similarityDelta = 0;
        double tasteDelta = 0;
        double discoveryDelta = 0;
        switch (feedbackType) {
            case LIKE, MORE_LIKE_THIS -> {
                similarityDelta = FEEDBACK_STEP / 2;
                tasteDelta = FEEDBACK_STEP / 2;
            }
            case DISLIKE -> {
                similarityDelta = -FEEDBACK_STEP / 2;
                tasteDelta = -FEEDBACK_STEP / 2;
            }
            case ALREADY_KNOW, TOO_SIMILAR -> discoveryDelta = FEEDBACK_STEP;
            case TOO_UNFAMILIAR -> discoveryDelta = -FEEDBACK_STEP;
            case LESS_OF_GENRE -> {
                return;
            }
        }

        RecommendationWeights userWeights = weightsRepository.findByUser(user).orElseGet(() -> cloneGlobalDefaultFor(user));
        double currentTotal = userWeights.getSimilarityWeight() + userWeights.getTasteWeight()
            + userWeights.getDiscoveryWeight() + userWeights.getPopularityWeight();

        double newSimilarity = clampWeight(userWeights.getSimilarityWeight() + similarityDelta);
        double newTaste = clampWeight(userWeights.getTasteWeight() + tasteDelta);
        double newDiscovery = clampWeight(userWeights.getDiscoveryWeight() + discoveryDelta);
        double newPopularity = clampWeight(userWeights.getPopularityWeight());
        double newTotal = newSimilarity + newTaste + newDiscovery + newPopularity;
        double scale = currentTotal / newTotal;

        userWeights.setSimilarityWeight(newSimilarity * scale);
        userWeights.setTasteWeight(newTaste * scale);
        userWeights.setDiscoveryWeight(newDiscovery * scale);
        userWeights.setPopularityWeight(newPopularity * scale);
        userWeights.setUpdatedAt(Instant.now());
        weightsRepository.save(userWeights);
    }

    private RecommendationWeights cloneGlobalDefaultFor(User user) {
        RecommendationWeights global = weightsRepository.findByUserIsNull()
            .orElseThrow(() -> new IllegalStateException(
                "No recommendation_weights row configured - V4__recommendations.sql should have inserted a default"));
        RecommendationWeights userWeights = new RecommendationWeights();
        userWeights.setUser(user);
        userWeights.setSimilarityWeight(global.getSimilarityWeight());
        userWeights.setTasteWeight(global.getTasteWeight());
        userWeights.setDiscoveryWeight(global.getDiscoveryWeight());
        userWeights.setPopularityWeight(global.getPopularityWeight());
        userWeights.setRepetitionWeight(global.getRepetitionWeight());
        userWeights.setUpdatedAt(Instant.now());
        return userWeights;
    }

    private double clampWeight(double value) {
        return Math.max(MIN_WEIGHT, Math.min(MAX_WEIGHT, value));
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
