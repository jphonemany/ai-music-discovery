package com.aimusicdiscovery.backend.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
import com.aimusicdiscovery.backend.recommendation.dto.PlaylistTrackInfoDto;
import com.aimusicdiscovery.backend.repository.PlaylistAnalysisRepository;
import com.aimusicdiscovery.backend.repository.PlaylistRepository;
import com.aimusicdiscovery.backend.repository.PlaylistTrackRepository;
import com.aimusicdiscovery.backend.web.error.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Playlist health analysis (recommendation-design.md §8, FR-9). Genre
 * consistency and near-duplicate detection are delegated to the Python
 * service (Last.fm tags + embeddings); artist repetition, popularity
 * balance, exact duplicates, and discovery balance are pure math over data
 * already ingested, so they stay here. See docs/roadmap.md Stage 10 notes.
 */
@Service
public class PlaylistAnalysisService {

    private static final double W_GENRE = 0.25;
    private static final double W_ARTIST = 0.25;
    private static final double W_POPULARITY = 0.15;
    private static final double W_DUPLICATE = 0.20;
    private static final double W_DISCOVERY = 0.15;

    // "Peaks around 40% new" from recommendation-design.md §8's default
    // 60%-familiar/40%-new target ratio, given the same triangular-band
    // treatment as genreConsistency (which does have a documented band) -
    // this specific ±0.1 tolerance is this implementation's own choice,
    // not independently specified in the doc.
    private static final double DISCOVERY_BAND_LOW = 0.3;
    private static final double DISCOVERY_BAND_HIGH = 0.5;

    private static final String TIME_RANGE = "medium_term";

    private final PlaylistRepository playlistRepository;
    private final PlaylistTrackRepository playlistTrackRepository;
    private final PlaylistAnalysisRepository playlistAnalysisRepository;
    private final SpotifyIngestionService ingestionService;
    private final RecommendationServiceClient recommendationServiceClient;
    private final ObjectMapper objectMapper;

    public PlaylistAnalysisService(
        PlaylistRepository playlistRepository,
        PlaylistTrackRepository playlistTrackRepository,
        PlaylistAnalysisRepository playlistAnalysisRepository,
        SpotifyIngestionService ingestionService,
        RecommendationServiceClient recommendationServiceClient,
        ObjectMapper objectMapper
    ) {
        this.playlistRepository = playlistRepository;
        this.playlistTrackRepository = playlistTrackRepository;
        this.playlistAnalysisRepository = playlistAnalysisRepository;
        this.ingestionService = ingestionService;
        this.recommendationServiceClient = recommendationServiceClient;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public PlaylistHealthReportDto analyze(User user, Long playlistId) {
        Playlist playlist = playlistRepository.findById(playlistId)
            .filter(p -> p.getUser().getId().equals(user.getId()))
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Playlist not found."));

        boolean hasCachedTracks = !playlistTrackRepository.findByPlaylistOrderByIdPositionAsc(playlist).isEmpty();
        String snapshotBefore = playlist.getSnapshotId();
        Playlist updated = ingestionService.syncPlaylistMetadata(user, playlist);
        boolean snapshotChanged = !hasCachedTracks
            || snapshotBefore == null
            || !snapshotBefore.equals(updated.getSnapshotId());
        if (snapshotChanged) {
            ingestionService.syncPlaylistTracks(user, updated);
        }

        Optional<PlaylistAnalysis> cached = playlistAnalysisRepository
            .findByPlaylistAndSpotifySnapshotId(updated, updated.getSnapshotId());
        if (cached.isPresent()) {
            return readReport(cached.get());
        }

        List<Track> tracks = playlistTrackRepository.findByPlaylistOrderByIdPositionAsc(updated).stream()
            .map(PlaylistTrack::getTrack)
            .toList();
        if (tracks.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "This playlist has no tracks to analyze.");
        }

        PlaylistHealthReportDto report = compute(user, tracks);
        persist(updated, report);
        return report;
    }

    private PlaylistHealthReportDto compute(User user, List<Track> tracks) {
        List<PlaylistTrackInfoDto> trackInfos = tracks.stream()
            .map(t -> new PlaylistTrackInfoDto(t.getSpotifyTrackId(), t.getTitle(), t.getArtistName()))
            .toList();
        Optional<PlaylistAnalysisResponseDto> pythonResult =
            recommendationServiceClient.analyzePlaylistContent(new PlaylistAnalysisRequestDto(trackInfos));

        Double genreConsistency = pythonResult.map(PlaylistAnalysisResponseDto::genre_consistency).orElse(null);
        String genreConsistencyNote = pythonResult
            .map(PlaylistAnalysisResponseDto::genre_consistency_note)
            .orElse(pythonResult.isPresent() ? null
                : "Genre analysis is unavailable right now - the recommendation service didn't respond.");
        List<String> topGenres = pythonResult.map(PlaylistAnalysisResponseDto::top_genres).orElse(List.of());
        List<NearDuplicatePairDto> nearDuplicates = pythonResult
            .map(PlaylistAnalysisResponseDto::near_duplicate_pairs)
            .orElse(List.of());

        DuplicateResult duplicates = computeDuplicates(tracks, nearDuplicates);
        double artistRepetitionHhi = computeArtistRepetitionHhi(tracks);
        PopularityResult popularity = computePopularityBalance(tracks);
        double discoveryBalance = computeDiscoveryBalance(user, tracks);

        List<WeightedComponent> components = new ArrayList<>();
        if (genreConsistency != null) {
            components.add(new WeightedComponent(W_GENRE, genreConsistency));
        }
        components.add(new WeightedComponent(W_ARTIST, 1.0 - artistRepetitionHhi));
        if (popularity.score() != null) {
            components.add(new WeightedComponent(W_POPULARITY, popularity.score()));
        }
        components.add(new WeightedComponent(W_DUPLICATE, 1.0 - duplicates.rate()));
        components.add(new WeightedComponent(W_DISCOVERY, discoveryBalance));
        double healthScore = weightedAverage(components);

        int artistRepetitionScore = toScore(1.0 - artistRepetitionHhi);
        Integer genreConsistencyScore = genreConsistency != null ? toScore(genreConsistency) : null;
        Integer popularityBalanceScore = popularity.score() != null ? toScore(popularity.score()) : null;
        int duplicateRateScore = toScore(1.0 - duplicates.rate());
        int discoveryBalanceScore = toScore(discoveryBalance);

        List<String> strengths = new ArrayList<>();
        List<String> weaknesses = new ArrayList<>();
        List<String> suggestions = new ArrayList<>();
        describeArtistRepetition(tracks, artistRepetitionHhi, strengths, weaknesses, suggestions);
        describeGenreConsistency(genreConsistencyScore, topGenres, strengths, weaknesses, suggestions);
        describePopularityBalance(popularityBalanceScore, strengths, weaknesses, suggestions);
        describeDuplicates(duplicates.count(), strengths, weaknesses, suggestions);
        describeDiscoveryBalance(discoveryBalanceScore, strengths, weaknesses, suggestions);

        return new PlaylistHealthReportDto(
            toScore(healthScore), genreConsistencyScore, genreConsistencyNote, topGenres,
            artistRepetitionScore, popularityBalanceScore, popularity.note(), duplicateRateScore,
            duplicates.count(), discoveryBalanceScore, strengths, weaknesses, suggestions);
    }

    private double weightedAverage(List<WeightedComponent> components) {
        double totalWeight = components.stream().mapToDouble(WeightedComponent::weight).sum();
        if (totalWeight <= 0) {
            return 0.0;
        }
        double weightedSum = components.stream().mapToDouble(c -> c.weight() * c.value()).sum();
        return weightedSum / totalWeight;
    }

    private int toScore(double fraction) {
        return (int) Math.round(100 * Math.max(0.0, Math.min(1.0, fraction)));
    }

    // --- Artist repetition (HHI over the playlist's own artist distribution, unweighted by rank) ---

    private double computeArtistRepetitionHhi(List<Track> tracks) {
        Map<String, Long> countsByArtist = tracks.stream()
            .collect(Collectors.groupingBy(Track::getArtistName, Collectors.counting()));
        int total = tracks.size();
        return countsByArtist.values().stream()
            .mapToDouble(count -> Math.pow((double) count / total, 2))
            .sum();
    }

    private void describeArtistRepetition(
        List<Track> tracks, double hhi, List<String> strengths, List<String> weaknesses, List<String> suggestions
    ) {
        Map<String, Long> countsByArtist = tracks.stream()
            .collect(Collectors.groupingBy(Track::getArtistName, Collectors.counting()));
        long topThreeCount = countsByArtist.values().stream()
            .sorted(java.util.Comparator.reverseOrder())
            .limit(3)
            .mapToLong(Long::longValue)
            .sum();
        int topThreeShare = (int) Math.round(100.0 * topThreeCount / tracks.size());
        if (hhi > 0.15) {
            weaknesses.add(topThreeShare + "% of tracks come from your top 3 artists.");
            suggestions.add("Spread tracks across more artists to reduce repetition.");
        } else if (hhi < 0.08) {
            strengths.add("Tracks are spread evenly across artists (top 3 make up only " + topThreeShare + "%).");
        }
    }

    // --- Popularity balance (stddev of Spotify's own popularity field) ---

    private record PopularityResult(Double score, String note) {
    }

    private PopularityResult computePopularityBalance(List<Track> tracks) {
        List<Integer> popularities = tracks.stream()
            .map(Track::getPopularity)
            .filter(Objects::nonNull)
            .toList();
        if (popularities.size() < Math.max(3, tracks.size() / 2)) {
            return new PopularityResult(null,
                "Spotify popularity data is unavailable for most tracks in this playlist.");
        }
        double mean = popularities.stream().mapToInt(Integer::intValue).average().orElse(0);
        double variance = popularities.stream().mapToDouble(p -> Math.pow(p - mean, 2)).average().orElse(0);
        double stddev = Math.sqrt(variance);
        double score = Math.max(0.0, Math.min(1.0, 1.0 - stddev / 50.0));
        return new PopularityResult(score, null);
    }

    private void describePopularityBalance(
        Integer score, List<String> strengths, List<String> weaknesses, List<String> suggestions
    ) {
        if (score == null) {
            return;
        }
        if (score < 50) {
            weaknesses.add("Track popularity varies widely - obscure tracks sit next to mainstream hits.");
            suggestions.add("Consider grouping tracks with a more consistent popularity level.");
        } else if (score > 80) {
            strengths.add("Tracks have a consistent popularity level throughout.");
        }
    }

    // --- Duplicates (exact by spotify_track_id + near via Python embeddings), merged with union-find ---

    private record DuplicateResult(double rate, int count) {
    }

    private DuplicateResult computeDuplicates(List<Track> tracks, List<NearDuplicatePairDto> nearDuplicatePairs) {
        int n = tracks.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = i;
        }

        Map<String, Integer> firstIndexOfId = new HashMap<>();
        for (int i = 0; i < n; i++) {
            String id = tracks.get(i).getSpotifyTrackId();
            Integer firstIndex = firstIndexOfId.putIfAbsent(id, i);
            if (firstIndex != null) {
                union(parent, firstIndex, i);
            }
        }
        for (NearDuplicatePairDto pair : nearDuplicatePairs) {
            Integer posA = firstIndexOfId.get(pair.track_id_a());
            Integer posB = firstIndexOfId.get(pair.track_id_b());
            if (posA != null && posB != null) {
                union(parent, posA, posB);
            }
        }

        Set<Integer> distinctGroups = new HashSet<>();
        for (int i = 0; i < n; i++) {
            distinctGroups.add(find(parent, i));
        }
        int duplicateCount = n - distinctGroups.size();
        return new DuplicateResult((double) duplicateCount / n, duplicateCount);
    }

    private int find(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    private void union(int[] parent, int a, int b) {
        int rootA = find(parent, a);
        int rootB = find(parent, b);
        if (rootA != rootB) {
            parent[rootA] = rootB;
        }
    }

    private void describeDuplicates(
        int duplicateCount, List<String> strengths, List<String> weaknesses, List<String> suggestions
    ) {
        if (duplicateCount > 0) {
            weaknesses.add(duplicateCount + (duplicateCount == 1 ? " duplicate or near-duplicate track found."
                : " duplicate or near-duplicate tracks found."));
            suggestions.add("Remove duplicate or near-duplicate tracks (e.g. different versions of the same song).");
        } else {
            strengths.add("No duplicate or near-duplicate tracks found.");
        }
    }

    // --- Genre consistency (delegated to Python; this just turns the score into strengths/weaknesses) ---

    private void describeGenreConsistency(
        Integer score, List<String> topGenres, List<String> strengths, List<String> weaknesses, List<String> suggestions
    ) {
        if (score == null) {
            return;
        }
        String genreList = topGenres.isEmpty() ? "its top genres" : String.join(", ", topGenres);
        if (score < 40) {
            weaknesses.add("Genres feel inconsistent - tracks span many different styles with little in common.");
            suggestions.add("Consider splitting this into more focused playlists by genre.");
        } else if (score >= 80) {
            strengths.add("Strong genre identity: " + genreList + " give this playlist a consistent feel.");
        }
    }

    // --- Discovery balance (familiar vs. new, using already-ingested top-tracks/recently-played data) ---

    private double computeDiscoveryBalance(User user, List<Track> tracks) {
        List<Track> topTracks = ingestionService.syncTopTracks(user, TIME_RANGE);
        List<ListeningEvent> recentlyPlayed = ingestionService.syncRecentlyPlayed(user);

        Set<Long> knownTrackIds = new HashSet<>();
        topTracks.forEach(t -> knownTrackIds.add(t.getId()));
        recentlyPlayed.forEach(e -> knownTrackIds.add(e.getTrack().getId()));

        long newCount = tracks.stream().filter(t -> !knownTrackIds.contains(t.getId())).count();
        double newFraction = (double) newCount / tracks.size();
        return triangularBandScore(newFraction, DISCOVERY_BAND_LOW, DISCOVERY_BAND_HIGH);
    }

    private void describeDiscoveryBalance(
        int score, List<String> strengths, List<String> weaknesses, List<String> suggestions
    ) {
        if (score < 50) {
            weaknesses.add("This playlist leans heavily toward either very familiar or very unfamiliar tracks.");
            suggestions.add("Mix in a few more (or fewer) tracks you don't already know for a better discovery balance.");
        } else if (score >= 85) {
            strengths.add("Good balance of familiar and new tracks.");
        }
    }

    /** Same shape as scoring.py's triangular_band_score - kept as a small, independent Java copy rather than a cross-language shared library. */
    private double triangularBandScore(double value, double low, double high) {
        if (value < low) {
            return low > 0 ? value / low : 1.0;
        }
        if (value <= high) {
            return 1.0;
        }
        if (high >= 1.0) {
            return 1.0;
        }
        return Math.max(0.0, 1.0 - (value - high) / (1.0 - high));
    }

    private record WeightedComponent(double weight, double value) {
    }

    // --- Caching ---

    private void persist(Playlist playlist, PlaylistHealthReportDto report) {
        try {
            String json = objectMapper.writeValueAsString(report);
            PlaylistAnalysis analysis = new PlaylistAnalysis(playlist, playlist.getSnapshotId(), report.healthScore(), json);
            playlistAnalysisRepository.save(analysis);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize playlist analysis", e);
        }
    }

    private PlaylistHealthReportDto readReport(PlaylistAnalysis analysis) {
        try {
            return objectMapper.readValue(analysis.getAnalysisJson(), PlaylistHealthReportDto.class);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to parse cached playlist analysis", e);
        }
    }
}
