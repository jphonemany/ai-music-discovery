package com.aimusicdiscovery.backend.service;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.aimusicdiscovery.backend.dto.PlaylistControlsDto;
import com.aimusicdiscovery.backend.dto.PlaylistPreferencesResponseDto;
import com.aimusicdiscovery.backend.dto.PlaylistPreviewDto;
import com.aimusicdiscovery.backend.dto.PlaylistTrackPreviewDto;
import com.aimusicdiscovery.backend.entity.Artist;
import com.aimusicdiscovery.backend.entity.RecommendationWeights;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.recommendation.RecommendationServiceClient;
import com.aimusicdiscovery.backend.recommendation.dto.PlaylistPreferencesDto;
import com.aimusicdiscovery.backend.recommendation.dto.RankRequest;
import com.aimusicdiscovery.backend.recommendation.dto.RankResponse;
import com.aimusicdiscovery.backend.recommendation.dto.RankedCandidateDto;
import com.aimusicdiscovery.backend.recommendation.dto.SeedArtistDto;
import com.aimusicdiscovery.backend.recommendation.dto.WeightsDto;
import com.aimusicdiscovery.backend.repository.RecommendationWeightsRepository;
import com.aimusicdiscovery.backend.spotify.SpotifyApiClient;

/**
 * NL playlist generation (recommendation-design.md §5): parses a free-text
 * prompt into structured preferences, then runs the same §3 ranking pipeline
 * as RecommendationService, constrained by those preferences, and returns an
 * unsaved preview (api-contract.md §7). Saving to Spotify and regenerating a
 * single track are Stage 9 scope - this only produces the candidate list.
 */
@Service
public class PlaylistGenerationService {

    private static final Logger log = LoggerFactory.getLogger(PlaylistGenerationService.class);

    private static final String TIME_RANGE = "medium_term";
    private static final int DEFAULT_LIMIT = 20;

    private final SpotifyIngestionService ingestionService;
    private final SpotifyTokenService spotifyTokenService;
    private final SpotifyApiClient spotifyApiClient;
    private final RecommendationServiceClient recommendationServiceClient;
    private final RecommendationWeightsRepository weightsRepository;

    public PlaylistGenerationService(
        SpotifyIngestionService ingestionService,
        SpotifyTokenService spotifyTokenService,
        SpotifyApiClient spotifyApiClient,
        RecommendationServiceClient recommendationServiceClient,
        RecommendationWeightsRepository weightsRepository
    ) {
        this.ingestionService = ingestionService;
        this.spotifyTokenService = spotifyTokenService;
        this.spotifyApiClient = spotifyApiClient;
        this.recommendationServiceClient = recommendationServiceClient;
        this.weightsRepository = weightsRepository;
    }

    public PlaylistPreviewDto generatePreview(User user, String prompt, PlaylistControlsDto controls) {
        PlaylistPreferencesDto preferences = applyControls(recommendationServiceClient.parsePrompt(prompt), controls);

        List<Artist> topArtists = ingestionService.syncTopArtists(user, TIME_RANGE);
        if (topArtists.isEmpty()) {
            log.info("No top artists available for user {} (medium_term) - nothing to seed a playlist from", user.getId());
            return new PlaylistPreviewDto(prompt, PlaylistPreferencesResponseDto.from(preferences), List.of());
        }

        List<SeedArtistDto> seedArtists = new ArrayList<>();
        List<String> knownArtistNames = new ArrayList<>();
        for (int i = 0; i < topArtists.size(); i++) {
            Artist artist = topArtists.get(i);
            seedArtists.add(new SeedArtistDto(artist.getName(), artist.getSpotifyArtistId(), i + 1));
            knownArtistNames.add(artist.getName());
        }

        WeightsDto weights = WeightsDto.from(currentWeights(user));
        int limit = controls != null && controls.length() != null ? controls.length() : DEFAULT_LIMIT;
        RankRequest request = new RankRequest(seedArtists, knownArtistNames, weights, limit, preferences);
        RankResponse response = recommendationServiceClient.rank(request);

        String accessToken = spotifyTokenService.getValidAccessToken(user);
        List<PlaylistTrackPreviewDto> tracks = new ArrayList<>();
        for (RankedCandidateDto candidate : response.candidates()) {
            spotifyApiClient.searchTrackByArtist(accessToken, candidate.artist_name())
                .map(ingestionService::upsertTrack)
                .ifPresentOrElse(
                    track -> tracks.add(PlaylistTrackPreviewDto.from(track, candidate)),
                    () -> log.info("Spotify search returned no track for candidate artist '{}' - skipping",
                        candidate.artist_name()));
        }
        return new PlaylistPreviewDto(prompt, PlaylistPreferencesResponseDto.from(preferences), tracks);
    }

    // discoveryLevel/familiarity are explicit user sliders, so they take
    // precedence over whatever the prompt was parsed into; discoveryLevel wins
    // if both are given. genreDiversity is accepted but not yet applied to
    // scoring - deferred, not silently dropped (see docs/roadmap.md Stage 8 notes).
    private PlaylistPreferencesDto applyControls(PlaylistPreferencesDto parsed, PlaylistControlsDto controls) {
        if (controls == null) {
            return parsed;
        }
        Double novelty = controls.discoveryLevel() != null ? controls.discoveryLevel()
            : controls.familiarity() != null ? 1.0 - controls.familiarity() : null;
        if (novelty == null) {
            return parsed;
        }
        return new PlaylistPreferencesDto(
            parsed.mood(), parsed.energy(), parsed.genres(), parsed.vocal_preference(), novelty, 1.0 - novelty);
    }

    private RecommendationWeights currentWeights(User user) {
        return weightsRepository.findByUser(user)
            .or(weightsRepository::findByUserIsNull)
            .orElseThrow(() -> new IllegalStateException(
                "No recommendation_weights row configured - V4__recommendations.sql should have inserted a default"));
    }
}
