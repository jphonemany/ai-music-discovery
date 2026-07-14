package com.aimusicdiscovery.backend.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.aimusicdiscovery.backend.dto.PlaylistControlsDto;
import com.aimusicdiscovery.backend.dto.PlaylistPreferencesResponseDto;
import com.aimusicdiscovery.backend.dto.PlaylistPreviewDto;
import com.aimusicdiscovery.backend.dto.PlaylistSummaryDto;
import com.aimusicdiscovery.backend.dto.PlaylistTrackPreviewDto;
import com.aimusicdiscovery.backend.dto.TrackDto;
import com.aimusicdiscovery.backend.entity.Artist;
import com.aimusicdiscovery.backend.entity.Playlist;
import com.aimusicdiscovery.backend.entity.PlaylistPreview;
import com.aimusicdiscovery.backend.entity.PlaylistTrack;
import com.aimusicdiscovery.backend.entity.RecommendationWeights;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.recommendation.RecommendationServiceClient;
import com.aimusicdiscovery.backend.recommendation.dto.PlaylistPreferencesDto;
import com.aimusicdiscovery.backend.recommendation.dto.RankRequest;
import com.aimusicdiscovery.backend.recommendation.dto.RankResponse;
import com.aimusicdiscovery.backend.recommendation.dto.RankedCandidateDto;
import com.aimusicdiscovery.backend.recommendation.dto.SeedArtistDto;
import com.aimusicdiscovery.backend.recommendation.dto.WeightsDto;
import com.aimusicdiscovery.backend.repository.PlaylistPreviewRepository;
import com.aimusicdiscovery.backend.repository.PlaylistRepository;
import com.aimusicdiscovery.backend.repository.PlaylistTrackRepository;
import com.aimusicdiscovery.backend.repository.RecommendationWeightsRepository;
import com.aimusicdiscovery.backend.repository.TrackRepository;
import com.aimusicdiscovery.backend.spotify.SpotifyApiClient;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyPlaylistCreated;
import com.aimusicdiscovery.backend.web.error.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * NL playlist generation (recommendation-design.md §5): parses a free-text
 * prompt into structured preferences, then runs the same §3 ranking pipeline
 * as RecommendationService, constrained by those preferences, and persists an
 * unsaved preview (api-contract.md §7 - "returns a preview candidate list, not
 * yet saved"). Stage 9 adds regenerating a single track and saving the
 * preview as a real Spotify playlist.
 */
@Service
public class PlaylistGenerationService {

    private static final Logger log = LoggerFactory.getLogger(PlaylistGenerationService.class);

    private static final String TIME_RANGE = "medium_term";
    private static final int DEFAULT_LIMIT = 20;
    // Small buffer, not the full candidate pool: regenerate only needs one
    // usable replacement, and this keeps the request cheap and fast.
    private static final int REGENERATE_CANDIDATE_LIMIT = 5;

    private final SpotifyIngestionService ingestionService;
    private final SpotifyTokenService spotifyTokenService;
    private final SpotifyApiClient spotifyApiClient;
    private final RecommendationServiceClient recommendationServiceClient;
    private final RecommendationWeightsRepository weightsRepository;
    private final PlaylistPreviewRepository playlistPreviewRepository;
    private final PlaylistRepository playlistRepository;
    private final PlaylistTrackRepository playlistTrackRepository;
    private final TrackRepository trackRepository;
    private final ObjectMapper objectMapper;

    public PlaylistGenerationService(
        SpotifyIngestionService ingestionService,
        SpotifyTokenService spotifyTokenService,
        SpotifyApiClient spotifyApiClient,
        RecommendationServiceClient recommendationServiceClient,
        RecommendationWeightsRepository weightsRepository,
        PlaylistPreviewRepository playlistPreviewRepository,
        PlaylistRepository playlistRepository,
        PlaylistTrackRepository playlistTrackRepository,
        TrackRepository trackRepository,
        ObjectMapper objectMapper
    ) {
        this.ingestionService = ingestionService;
        this.spotifyTokenService = spotifyTokenService;
        this.spotifyApiClient = spotifyApiClient;
        this.recommendationServiceClient = recommendationServiceClient;
        this.weightsRepository = weightsRepository;
        this.playlistPreviewRepository = playlistPreviewRepository;
        this.playlistRepository = playlistRepository;
        this.playlistTrackRepository = playlistTrackRepository;
        this.trackRepository = trackRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public PlaylistPreviewDto generatePreview(User user, String prompt, PlaylistControlsDto controls) {
        PlaylistPreferencesDto preferences = applyControls(recommendationServiceClient.parsePrompt(prompt), controls);

        List<Artist> topArtists = ingestionService.syncTopArtists(user, TIME_RANGE);
        if (topArtists.isEmpty()) {
            log.info("No top artists available for user {} (medium_term) - nothing to seed a playlist from", user.getId());
            PlaylistPreview preview = persistPreview(user, prompt, preferences, List.of());
            return new PlaylistPreviewDto(preview.getId(), prompt, PlaylistPreferencesResponseDto.from(preferences), List.of());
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
        List<PreviewTrackEntry> entries = new ArrayList<>();
        for (RankedCandidateDto candidate : response.candidates()) {
            spotifyApiClient.searchTrackByArtist(accessToken, candidate.artist_name())
                .map(ingestionService::upsertTrack)
                .ifPresentOrElse(
                    track -> entries.add(toEntry(track, candidate)),
                    () -> log.info("Spotify search returned no track for candidate artist '{}' - skipping",
                        candidate.artist_name()));
        }

        PlaylistPreview preview = persistPreview(user, prompt, preferences, entries);
        return toDto(preview, entries);
    }

    /** Replaces one track in an in-progress preview (api-contract.md §7), excluding every artist already used in it. */
    @Transactional
    public PlaylistPreviewDto regenerateTrack(User user, Long previewId, int position) {
        try {
            return doRegenerateTrack(user, previewId, position);
        } catch (OptimisticLockingFailureException e) {
            // Real race hit during live verification: a save-to-spotify call
            // deleted this same preview while a regenerate-track call for it
            // was still in flight, so the pending UPDATE affected zero rows.
            throw new ApiException(HttpStatus.CONFLICT, "PLAYLIST_PREVIEW_CONFLICT",
                "This preview was just saved or modified by another request - refresh and try again.");
        }
    }

    private PlaylistPreviewDto doRegenerateTrack(User user, Long previewId, int position) {
        PlaylistPreview preview = requirePreview(user, previewId);
        List<PreviewTrackEntry> entries = readEntries(preview);
        if (position < 0 || position >= entries.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                "position " + position + " is out of range for this preview.");
        }
        PlaylistPreferencesDto preferences = readPreferences(preview);

        List<Artist> topArtists = ingestionService.syncTopArtists(user, TIME_RANGE);
        List<SeedArtistDto> seedArtists = new ArrayList<>();
        List<String> knownArtistNames = new ArrayList<>();
        for (int i = 0; i < topArtists.size(); i++) {
            Artist artist = topArtists.get(i);
            seedArtists.add(new SeedArtistDto(artist.getName(), artist.getSpotifyArtistId(), i + 1));
            knownArtistNames.add(artist.getName());
        }
        Set<Long> currentTrackIds = entries.stream().map(PreviewTrackEntry::trackId).collect(Collectors.toSet());
        trackRepository.findAllById(currentTrackIds).forEach(t -> knownArtistNames.add(t.getArtistName()));

        WeightsDto weights = WeightsDto.from(currentWeights(user));
        RankRequest request = new RankRequest(
            seedArtists, knownArtistNames, weights, REGENERATE_CANDIDATE_LIMIT, preferences);
        RankResponse response = recommendationServiceClient.rank(request);

        String accessToken = spotifyTokenService.getValidAccessToken(user);
        for (RankedCandidateDto candidate : response.candidates()) {
            Optional<Track> resolved = spotifyApiClient.searchTrackByArtist(accessToken, candidate.artist_name())
                .map(ingestionService::upsertTrack);
            if (resolved.isPresent()) {
                entries.set(position, toEntry(resolved.get(), candidate));
                preview.setTracksJson(writeJson(entries));
                preview.touch();
                playlistPreviewRepository.save(preview);
                return toDto(preview, entries);
            }
        }
        throw new ApiException(HttpStatus.BAD_GATEWAY, "RECOMMENDATION_SERVICE_UNAVAILABLE",
            "Couldn't find a replacement track right now - try again.");
    }

    /** Creates the real Spotify playlist, adds the tracks, persists it locally, and consumes the preview. */
    @Transactional
    public PlaylistSummaryDto saveToSpotify(User user, Long previewId) {
        try {
            return doSaveToSpotify(user, previewId);
        } catch (OptimisticLockingFailureException e) {
            throw new ApiException(HttpStatus.CONFLICT, "PLAYLIST_PREVIEW_CONFLICT",
                "This preview was just modified by another request - refresh and try again.");
        }
    }

    private PlaylistSummaryDto doSaveToSpotify(User user, Long previewId) {
        PlaylistPreview preview = requirePreview(user, previewId);
        List<PreviewTrackEntry> entries = readEntries(preview);
        if (entries.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "This preview has no tracks to save.");
        }

        Map<Long, Track> tracksById = trackRepository
            .findAllById(entries.stream().map(PreviewTrackEntry::trackId).toList())
            .stream()
            .collect(Collectors.toMap(Track::getId, t -> t));
        List<Track> orderedTracks = entries.stream().map(e -> tracksById.get(e.trackId())).toList();

        String accessToken = spotifyTokenService.getValidAccessToken(user);
        String name = playlistName(preview.getPrompt());
        String description = "Generated by AI Music Discovery from the prompt: \"" + preview.getPrompt() + "\"";
        SpotifyPlaylistCreated created = spotifyApiClient.createPlaylist(accessToken, name, description);

        List<String> uris = orderedTracks.stream().map(t -> "spotify:track:" + t.getSpotifyTrackId()).toList();
        String snapshotId = spotifyApiClient.addTracksToPlaylist(accessToken, created.id(), uris);

        Playlist playlist = new Playlist(user, created.id(), created.name());
        playlist.setDescription(description);
        playlist.setSnapshotId(snapshotId);
        playlist.setGenerated(true);
        playlist.setGenerationPrompt(preview.getPrompt());
        playlist = playlistRepository.save(playlist);

        int position = 0;
        for (Track track : orderedTracks) {
            playlistTrackRepository.save(new PlaylistTrack(playlist, track, position++));
        }

        playlistPreviewRepository.delete(preview);
        return PlaylistSummaryDto.from(playlist);
    }

    private PlaylistPreview requirePreview(User user, Long previewId) {
        return playlistPreviewRepository.findByIdAndUser(previewId, user)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Playlist preview not found."));
    }

    private String playlistName(String prompt) {
        String trimmed = prompt.length() > 60 ? prompt.substring(0, 57) + "..." : prompt;
        return "AI Playlist: " + trimmed;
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

    private PlaylistPreview persistPreview(
        User user, String prompt, PlaylistPreferencesDto preferences, List<PreviewTrackEntry> entries
    ) {
        PlaylistPreview preview = new PlaylistPreview(user, prompt, writeJson(preferences), writeJson(entries));
        return playlistPreviewRepository.save(preview);
    }

    private PlaylistPreferencesDto readPreferences(PlaylistPreview preview) {
        try {
            return objectMapper.readValue(preview.getPreferencesJson(), PlaylistPreferencesDto.class);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to parse stored preview preferences", e);
        }
    }

    private List<PreviewTrackEntry> readEntries(PlaylistPreview preview) {
        try {
            PreviewTrackEntry[] array = objectMapper.readValue(preview.getTracksJson(), PreviewTrackEntry[].class);
            return new ArrayList<>(List.of(array));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to parse stored preview tracks", e);
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize playlist preview state", e);
        }
    }

    private PreviewTrackEntry toEntry(Track track, RankedCandidateDto candidate) {
        return new PreviewTrackEntry(
            track.getId(), candidate.recommendation_score(), candidate.content_similarity(),
            candidate.taste_match(), candidate.novelty_score(), candidate.popularity_score(),
            candidate.confidence_score(), candidate.matched_seed_artist(), candidate.matched_tags());
    }

    private PlaylistPreviewDto toDto(PlaylistPreview preview, List<PreviewTrackEntry> entries) {
        Map<Long, Track> tracksById = trackRepository
            .findAllById(entries.stream().map(PreviewTrackEntry::trackId).collect(Collectors.toCollection(HashSet::new)))
            .stream()
            .collect(Collectors.toMap(Track::getId, t -> t));
        List<PlaylistTrackPreviewDto> tracks = entries.stream()
            .map(e -> toTrackPreviewDto(tracksById.get(e.trackId()), e))
            .toList();
        PlaylistPreferencesDto preferences = readPreferences(preview);
        return new PlaylistPreviewDto(
            preview.getId(), preview.getPrompt(), PlaylistPreferencesResponseDto.from(preferences), tracks);
    }

    private PlaylistTrackPreviewDto toTrackPreviewDto(Track track, PreviewTrackEntry entry) {
        return new PlaylistTrackPreviewDto(
            TrackDto.from(track), entry.recommendationScore(), entry.similarityScore(),
            entry.tasteMatch(), entry.noveltyScore(), entry.popularityScore(), entry.confidenceScore(),
            entry.matchedSeedArtist(), entry.matchedTags());
    }

    private record PreviewTrackEntry(
        Long trackId,
        double recommendationScore,
        double similarityScore,
        double tasteMatch,
        double noveltyScore,
        double popularityScore,
        double confidenceScore,
        String matchedSeedArtist,
        List<String> matchedTags
    ) {
    }
}
