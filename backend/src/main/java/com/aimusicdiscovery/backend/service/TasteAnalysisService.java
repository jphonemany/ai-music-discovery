package com.aimusicdiscovery.backend.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.aimusicdiscovery.backend.config.CacheConfig;
import com.aimusicdiscovery.backend.dto.TasteComparisonDto;
import com.aimusicdiscovery.backend.entity.Artist;
import com.aimusicdiscovery.backend.entity.Genre;
import com.aimusicdiscovery.backend.entity.ListeningEvent;
import com.aimusicdiscovery.backend.entity.TasteSnapshot;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.ArtistRepository;
import com.aimusicdiscovery.backend.repository.TasteSnapshotRepository;
import com.aimusicdiscovery.backend.web.error.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Implements the formulas documented in docs/recommendation-design.md §7,
 * exactly - this class and that doc must be kept in sync; if you change one,
 * change the other.
 */
@Service
public class TasteAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(TasteAnalysisService.class);

    private static final int LOW_HIGH_THRESHOLD_LOW = 40;
    private static final int LOW_HIGH_THRESHOLD_HIGH = 70;
    private static final String TIME_RANGE = "medium_term";

    private final SpotifyIngestionService ingestionService;
    private final TasteSnapshotRepository tasteSnapshotRepository;
    private final ArtistRepository artistRepository;
    private final ObjectMapper objectMapper;

    public TasteAnalysisService(
        SpotifyIngestionService ingestionService,
        TasteSnapshotRepository tasteSnapshotRepository,
        ArtistRepository artistRepository,
        ObjectMapper objectMapper
    ) {
        this.ingestionService = ingestionService;
        this.tasteSnapshotRepository = tasteSnapshotRepository;
        this.artistRepository = artistRepository;
        this.objectMapper = objectMapper;
    }

    /**
     * GET /api/taste/profile: captures today's snapshot the first time it's
     * called each day. Cached per user for a bounded TTL (requirements.md's
     * Performance NFR) - both this and genres() (GET /api/taste/genres) call
     * getProfile(), and TasteDna.tsx fetches both on every page load, so the
     * cache also collapses that same-page-load duplicate computation, not
     * just repeat page loads.
     */
    @Cacheable(value = CacheConfig.TASTE_PROFILE_CACHE, key = "#user.id")
    @Transactional
    public TasteProfile getProfile(User user) {
        Computation computation = compute(user);
        LocalDate today = LocalDate.now();
        if (tasteSnapshotRepository.findByUserAndSnapshotDate(user, today).isEmpty()) {
            persistSnapshot(user, today, computation);
        }
        return computation.toProfile();
    }

    /**
     * POST /api/taste/snapshots: always (re)computes and upserts today's
     * snapshot - evicts the cached profile so the next getProfile() call
     * reflects it instead of serving a stale cached value until the TTL expires.
     */
    @CacheEvict(value = CacheConfig.TASTE_PROFILE_CACHE, key = "#user.id")
    @Transactional
    public TasteProfile forceSnapshot(User user) {
        Computation computation = compute(user);
        persistSnapshot(user, LocalDate.now(), computation);
        return computation.toProfile();
    }

    public List<TasteSnapshot> getHistory(User user) {
        return tasteSnapshotRepository.findByUserOrderBySnapshotDateDesc(user);
    }

    /**
     * GET /api/comparisons/snapshots?from={date}&to={date} (FR-12). Diffs two
     * of the user's own already-persisted snapshots - no new computation, no
     * new schema, just reading two existing rows. Doesn't require from < to;
     * a "comparison" the wrong way round just reports negative deltas rather
     * than being rejected, since it's the same user's own data either way.
     */
    public TasteComparisonDto compareSnapshots(User user, LocalDate from, LocalDate to) {
        TasteSnapshot fromSnapshot = tasteSnapshotRepository.findByUserAndSnapshotDate(user, from)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND",
                "No taste snapshot found for " + from + "."));
        TasteSnapshot toSnapshot = tasteSnapshotRepository.findByUserAndSnapshotDate(user, to)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND",
                "No taste snapshot found for " + to + "."));

        PreferenceData fromPrefs = parsePreferenceData(fromSnapshot);
        PreferenceData toPrefs = parsePreferenceData(toSnapshot);

        List<String> newGenres = fromPrefs.topGenres() == null || toPrefs.topGenres() == null
            ? List.of()
            : toPrefs.topGenres().stream().filter(g -> !fromPrefs.topGenres().contains(g)).toList();
        List<String> droppedGenres = fromPrefs.topGenres() == null || toPrefs.topGenres() == null
            ? List.of()
            : fromPrefs.topGenres().stream().filter(g -> !toPrefs.topGenres().contains(g)).toList();

        Set<String> fromArtistIds = fromPrefs.topArtistSpotifyIds() == null
            ? Set.of() : new HashSet<>(fromPrefs.topArtistSpotifyIds());
        Set<String> toArtistIds = toPrefs.topArtistSpotifyIds() == null
            ? Set.of() : new HashSet<>(toPrefs.topArtistSpotifyIds());
        Set<String> newArtistIds = toArtistIds.stream().filter(id -> !fromArtistIds.contains(id))
            .collect(java.util.stream.Collectors.toSet());
        Set<String> droppedArtistIds = fromArtistIds.stream().filter(id -> !toArtistIds.contains(id))
            .collect(java.util.stream.Collectors.toSet());

        return new TasteComparisonDto(
            from, to,
            scoreDelta(fromSnapshot.getGenreDiversityScore(), toSnapshot.getGenreDiversityScore()),
            scoreDelta(fromSnapshot.getArtistDiversityScore(), toSnapshot.getArtistDiversityScore()),
            scoreDelta(fromSnapshot.getDiscoveryScore(), toSnapshot.getDiscoveryScore()),
            scoreDelta(fromSnapshot.getFamiliarityScore(), toSnapshot.getFamiliarityScore()),
            newGenres, droppedGenres,
            artistNamesFor(newArtistIds), artistNamesFor(droppedArtistIds));
    }

    private Integer scoreDelta(Integer from, Integer to) {
        return from == null || to == null ? null : to - from;
    }

    // Snapshots only store Spotify artist IDs (see PreferenceData) - resolved
    // to names here rather than returning opaque IDs to the frontend, same
    // "no raw IDs in a response a human reads" convention as TrackDto/etc.
    private List<String> artistNamesFor(Set<String> spotifyArtistIds) {
        if (spotifyArtistIds.isEmpty()) {
            return List.of();
        }
        return artistRepository.findBySpotifyArtistIdIn(new ArrayList<>(spotifyArtistIds)).stream()
            .map(Artist::getName)
            .toList();
    }

    private Computation compute(User user) {
        List<Artist> topArtists = ingestionService.syncTopArtists(user, TIME_RANGE);
        List<Track> topTracks = ingestionService.syncTopTracks(user, TIME_RANGE);
        List<ListeningEvent> recentEvents = ingestionService.syncRecentlyPlayed(user);

        Map<Artist, Double> artistWeights = reciprocalRankWeights(topArtists);
        Map<String, Double> genreWeights = genreWeights(artistWeights);

        long artistsWithGenres = topArtists.stream().filter(a -> !a.getGenres().isEmpty()).count();
        long tracksWithPopularity = topTracks.stream().filter(t -> t.getPopularity() != null).count();
        log.info("Taste computation inputs for user {}: {} top artists ({} with genre data), "
                + "{} top tracks ({} with popularity data), {} recently-played",
            user.getId(), topArtists.size(), artistsWithGenres, topTracks.size(), tracksWithPopularity, recentEvents.size());

        Integer genreDiversityScore = shannonDiversityScore(genreWeights.values());
        String genreDiversityScoreNote = genreDiversityScore == null
            ? "Spotify returned no genre data for your top artists. Spotify has marked artist genre data as "
                + "deprecated and it's increasingly coming back empty, even though the request itself succeeds - "
                + "see docs/spotify-api-assessment.md. This score will populate once Last.fm-based genre tagging "
                + "lands in a later stage."
            : null;
        Integer artistDiversityScore = herfindahlDiversityScore(artistWeights.values());
        Integer explorationIndex = explorationIndex(topTracks);
        String explorationIndexNote = explorationIndex == null
            ? "Spotify returned no popularity data for your top tracks. Like artist genres, track popularity is "
                + "marked deprecated by Spotify and is increasingly coming back empty - see "
                + "docs/spotify-api-assessment.md."
            : null;
        Integer familiarityScore = familiarityScore(recentEvents, topTracks);
        String topGenre = genreWeights.entrySet().stream()
            .max(Map.Entry.comparingByValue())
            .map(Map.Entry::getKey)
            .orElse(null);
        Double topArtistConcentration = artistWeights.isEmpty() ? null : artistWeights.values().stream()
            .sorted(Comparator.reverseOrder())
            .limit(3)
            .mapToDouble(Double::doubleValue)
            .sum();
        String listeningStyle = listeningStyle(genreDiversityScore, explorationIndex);

        List<TasteProfile.GenreWeight> genreDistribution = genreWeights.entrySet().stream()
            .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
            .map(e -> new TasteProfile.GenreWeight(e.getKey(), e.getValue()))
            .toList();

        Set<String> currentArtistSpotifyIds = topArtists.stream()
            .map(Artist::getSpotifyArtistId)
            .filter(Objects::nonNull)
            .collect(java.util.stream.Collectors.toCollection(HashSet::new));

        TasteSnapshot priorSnapshot = tasteSnapshotRepository
            .findFirstByUserAndSnapshotDateBeforeOrderBySnapshotDateDesc(user, LocalDate.now())
            .orElse(null);
        Integer discoveryScore = null;
        String discoveryScoreNote = "Insufficient history: need at least one prior taste snapshot to compute a "
            + "discovery rate. Check back tomorrow after your next snapshot.";
        if (priorSnapshot != null && !currentArtistSpotifyIds.isEmpty()) {
            Set<String> priorArtistIds = parsePriorArtistIds(priorSnapshot);
            if (!priorArtistIds.isEmpty()) {
                long newCount = currentArtistSpotifyIds.stream().filter(id -> !priorArtistIds.contains(id)).count();
                discoveryScore = (int) Math.round(100.0 * newCount / currentArtistSpotifyIds.size());
                discoveryScoreNote = null;
            }
        }

        String familiarityScoreNote = familiarityScore == null
            ? "No recently-played tracks found for this account - can't compute how much of your recent listening "
                + "revisits your top tracks."
            : null;

        return new Computation(
            topGenre, genreDiversityScore, genreDiversityScoreNote, artistDiversityScore,
            explorationIndex, explorationIndexNote, discoveryScore, discoveryScoreNote,
            familiarityScore, familiarityScoreNote, listeningStyle, topArtistConcentration,
            genreDistribution, currentArtistSpotifyIds, topGenres(genreWeights));
    }

    private void persistSnapshot(User user, LocalDate date, Computation c) {
        TasteSnapshot snapshot = tasteSnapshotRepository.findByUserAndSnapshotDate(user, date)
            .orElseGet(() -> new TasteSnapshot(user, date));
        snapshot.setGenreDiversityScore(c.genreDiversityScore);
        snapshot.setArtistDiversityScore(c.artistDiversityScore);
        snapshot.setDiscoveryScore(c.discoveryScore);
        snapshot.setFamiliarityScore(c.familiarityScore);
        snapshot.setPreferenceDataJson(serializePreferenceData(c));
        tasteSnapshotRepository.save(snapshot);
    }

    // --- Weighting (see recommendation-design.md §7 for the "what weighted means" writeup) ---

    private Map<Artist, Double> reciprocalRankWeights(List<Artist> rankedArtists) {
        if (rankedArtists.isEmpty()) {
            return Map.of();
        }
        double totalReciprocal = 0;
        for (int i = 0; i < rankedArtists.size(); i++) {
            totalReciprocal += 1.0 / (i + 1);
        }
        Map<Artist, Double> weights = new LinkedHashMap<>();
        for (int i = 0; i < rankedArtists.size(); i++) {
            weights.put(rankedArtists.get(i), (1.0 / (i + 1)) / totalReciprocal);
        }
        return weights;
    }

    private Map<String, Double> genreWeights(Map<Artist, Double> artistWeights) {
        Map<String, Double> genreWeights = new HashMap<>();
        for (Map.Entry<Artist, Double> entry : artistWeights.entrySet()) {
            Set<Genre> genres = entry.getKey().getGenres();
            if (genres.isEmpty()) {
                continue;
            }
            double perGenre = entry.getValue() / genres.size();
            for (Genre genre : genres) {
                genreWeights.merge(genre.getName(), perGenre, Double::sum);
            }
        }
        return genreWeights;
    }

    // --- Score formulas (recommendation-design.md §7) ---

    private Integer shannonDiversityScore(java.util.Collection<Double> weights) {
        double sum = weights.stream().mapToDouble(Double::doubleValue).sum();
        if (weights.isEmpty() || sum <= 0) {
            return null;
        }
        int n = weights.size();
        if (n <= 1) {
            return 0;
        }
        double entropy = 0;
        for (double w : weights) {
            double p = w / sum;
            if (p > 0) {
                entropy -= p * (Math.log(p) / Math.log(2));
            }
        }
        double hMax = Math.log(n) / Math.log(2);
        return (int) Math.round(100 * entropy / hMax);
    }

    private Integer herfindahlDiversityScore(java.util.Collection<Double> artistWeights) {
        if (artistWeights.isEmpty()) {
            return null;
        }
        double hhi = artistWeights.stream().mapToDouble(w -> w * w).sum();
        return (int) Math.round(100 * (1 - hhi));
    }

    private Integer explorationIndex(List<Track> topTracks) {
        List<Integer> popularities = topTracks.stream()
            .map(Track::getPopularity)
            .filter(Objects::nonNull)
            .toList();
        if (popularities.isEmpty()) {
            return null;
        }
        double avg = popularities.stream().mapToInt(Integer::intValue).average().orElse(0);
        return (int) Math.round(100 - avg);
    }

    private Integer familiarityScore(List<ListeningEvent> recentEvents, List<Track> topTracks) {
        if (recentEvents.isEmpty()) {
            return null;
        }
        Set<Long> topTrackIds = topTracks.stream().map(Track::getId).collect(java.util.stream.Collectors.toSet());
        long familiar = recentEvents.stream().filter(e -> topTrackIds.contains(e.getTrack().getId())).count();
        return (int) Math.round(100.0 * familiar / recentEvents.size());
    }

    private String listeningStyle(Integer genreDiversityScore, Integer explorationIndex) {
        if (genreDiversityScore == null || explorationIndex == null) {
            return null;
        }
        String genrePart = bucket(genreDiversityScore, "Focused genre", "Balanced genre", "Eclectic");
        String explorationPart = bucket(explorationIndex, "mainstream", "moderately exploratory", "adventurous");
        return genrePart + " listener with " + explorationPart + " taste";
    }

    private String bucket(int score, String low, String mid, String high) {
        if (score < LOW_HIGH_THRESHOLD_LOW) {
            return low;
        }
        if (score < LOW_HIGH_THRESHOLD_HIGH) {
            return mid;
        }
        return high;
    }

    private List<String> topGenres(Map<String, Double> genreWeights) {
        return genreWeights.entrySet().stream()
            .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
            .limit(5)
            .map(Map.Entry::getKey)
            .toList();
    }

    // --- preference_data_json (drives discovery-rate comparison on the next snapshot) ---

    private record PreferenceData(List<String> topArtistSpotifyIds, List<String> topGenres) {
    }

    private String serializePreferenceData(Computation c) {
        try {
            return objectMapper.writeValueAsString(
                new PreferenceData(new ArrayList<>(c.currentArtistSpotifyIds), c.topGenres));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize taste snapshot preference data", e);
        }
    }

    private Set<String> parsePriorArtistIds(TasteSnapshot snapshot) {
        PreferenceData data = parsePreferenceData(snapshot);
        return data.topArtistSpotifyIds() == null ? Set.of() : new HashSet<>(data.topArtistSpotifyIds());
    }

    private PreferenceData parsePreferenceData(TasteSnapshot snapshot) {
        try {
            return objectMapper.readValue(snapshot.getPreferenceDataJson(), PreferenceData.class);
        } catch (Exception e) {
            return new PreferenceData(List.of(), List.of());
        }
    }

    private record Computation(
        String topGenre,
        Integer genreDiversityScore,
        String genreDiversityScoreNote,
        Integer artistDiversityScore,
        Integer explorationIndex,
        String explorationIndexNote,
        Integer discoveryScore,
        String discoveryScoreNote,
        Integer familiarityScore,
        String familiarityScoreNote,
        String listeningStyle,
        Double topArtistConcentration,
        List<TasteProfile.GenreWeight> genreDistribution,
        Set<String> currentArtistSpotifyIds,
        List<String> topGenres
    ) {
        TasteProfile toProfile() {
            return new TasteProfile(
                topGenre, genreDiversityScore, genreDiversityScoreNote, artistDiversityScore,
                explorationIndex, explorationIndexNote, discoveryScore, discoveryScoreNote,
                familiarityScore, familiarityScoreNote, listeningStyle, topArtistConcentration, genreDistribution);
        }
    }
}
