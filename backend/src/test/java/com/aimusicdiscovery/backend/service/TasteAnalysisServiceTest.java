package com.aimusicdiscovery.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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

class TasteAnalysisServiceTest {

    private SpotifyIngestionService ingestionService;
    private TasteSnapshotRepository tasteSnapshotRepository;
    private ArtistRepository artistRepository;
    private TasteAnalysisService service;
    private User user;

    @BeforeEach
    void setUp() {
        ingestionService = mock(SpotifyIngestionService.class);
        tasteSnapshotRepository = mock(TasteSnapshotRepository.class);
        artistRepository = mock(ArtistRepository.class);
        service = new TasteAnalysisService(ingestionService, tasteSnapshotRepository, artistRepository, new ObjectMapper());

        user = new User("spotify-user-1");
        user.setId(1L);

        when(tasteSnapshotRepository.findByUserAndSnapshotDate(any(), any())).thenReturn(Optional.empty());
        when(tasteSnapshotRepository.findFirstByUserAndSnapshotDateBeforeOrderBySnapshotDateDesc(any(), any()))
            .thenReturn(Optional.empty());
        when(tasteSnapshotRepository.save(any(TasteSnapshot.class))).thenAnswer(inv -> inv.getArgument(0));
        when(ingestionService.syncRecentlyPlayed(user)).thenReturn(List.of());
    }

    @Test
    void genreDiversity_twoArtistsRankedDifferently_matchesHandComputedEntropy() {
        Artist rank1 = artistWithGenres("a1", "Rank One", "pop");
        Artist rank2 = artistWithGenres("a2", "Rank Two", "rock");
        stubTopItems(List.of(rank1, rank2), List.of());

        TasteProfile profile = service.getProfile(user);

        // Reciprocal-rank weights: 1/1 and 1/2, normalized -> 0.667/0.333.
        // H(0.667, 0.333) = 0.918 bits; Hmax = log2(2) = 1 -> score = 92.
        assertThat(profile.genreDiversityScore()).isEqualTo(92);
    }

    @Test
    void genreDiversity_singleGenre_isZeroNotUndefined() {
        Artist onlyArtist = artistWithGenres("a1", "Only Artist", "pop");
        stubTopItems(List.of(onlyArtist), List.of());

        TasteProfile profile = service.getProfile(user);

        assertThat(profile.genreDiversityScore()).isEqualTo(0);
    }

    @Test
    void genreDiversity_noTopArtists_isNullNotZero() {
        stubTopItems(List.of(), List.of());

        TasteProfile profile = service.getProfile(user);

        assertThat(profile.genreDiversityScore()).isNull();
        assertThat(profile.artistDiversityScore()).isNull();
    }

    @Test
    void artistDiversity_matchesHandComputedHerfindahl() {
        Artist rank1 = artistWithGenres("a1", "Rank One", "pop");
        Artist rank2 = artistWithGenres("a2", "Rank Two", "rock");
        stubTopItems(List.of(rank1, rank2), List.of());

        TasteProfile profile = service.getProfile(user);

        // HHI = 0.667^2 + 0.333^2 = 0.5556 -> score = round(100*(1-0.5556)) = 44.
        assertThat(profile.artistDiversityScore()).isEqualTo(44);
    }

    @Test
    void explorationIndex_isInverseOfAveragePopularity() {
        Track t1 = trackWithPopularity("t1", 80);
        Track t2 = trackWithPopularity("t2", 60);
        stubTopItems(List.of(), List.of(t1, t2));

        TasteProfile profile = service.getProfile(user);

        assertThat(profile.explorationIndex()).isEqualTo(30); // 100 - avg(80,60)=70
    }

    @Test
    void explorationIndex_noTopTracks_isNull() {
        stubTopItems(List.of(), List.of());

        TasteProfile profile = service.getProfile(user);

        assertThat(profile.explorationIndex()).isNull();
    }

    @Test
    void familiarityScore_countsRecentPlaysThatAreAlsoTopTracks() {
        Track topTrack = trackWithPopularity("top1", 50);
        topTrack.setId(100L);
        Track otherTrack = trackWithPopularity("other1", 50);
        otherTrack.setId(200L);
        stubTopItems(List.of(), List.of(topTrack));

        ListeningEvent familiar1 = new ListeningEvent(user, topTrack, java.time.Instant.now(), ListeningEvent.Source.RECENTLY_PLAYED);
        ListeningEvent familiar2 = new ListeningEvent(user, topTrack, java.time.Instant.now(), ListeningEvent.Source.RECENTLY_PLAYED);
        ListeningEvent unfamiliar1 = new ListeningEvent(user, otherTrack, java.time.Instant.now(), ListeningEvent.Source.RECENTLY_PLAYED);
        ListeningEvent unfamiliar2 = new ListeningEvent(user, otherTrack, java.time.Instant.now(), ListeningEvent.Source.RECENTLY_PLAYED);
        when(ingestionService.syncRecentlyPlayed(user)).thenReturn(List.of(familiar1, familiar2, unfamiliar1, unfamiliar2));

        TasteProfile profile = service.getProfile(user);

        assertThat(profile.familiarityScore()).isEqualTo(50);
        assertThat(profile.familiarityScoreNote()).isNull();
    }

    @Test
    void familiarityScore_noRecentlyPlayed_isNullWithNote() {
        stubTopItems(List.of(), List.of());

        TasteProfile profile = service.getProfile(user);

        assertThat(profile.familiarityScore()).isNull();
        assertThat(profile.familiarityScoreNote()).isNotBlank();
    }

    @Test
    void discoveryScore_withNoPriorSnapshot_isNullWithNote() {
        Artist artist = artistWithGenres("a1", "Artist", "pop");
        stubTopItems(List.of(artist), List.of());

        TasteProfile profile = service.getProfile(user);

        assertThat(profile.discoveryScore()).isNull();
        assertThat(profile.discoveryScoreNote()).contains("prior taste snapshot");
    }

    @Test
    void discoveryScore_withPriorSnapshot_comparesArtistSets() throws Exception {
        Artist known = artistWithGenres("known-artist", "Known", "pop");
        Artist newArtist = artistWithGenres("new-artist", "New", "rock");
        stubTopItems(List.of(known, newArtist), List.of());

        ObjectMapper mapper = new ObjectMapper();
        String priorJson = mapper.writeValueAsString(java.util.Map.of(
            "topArtistSpotifyIds", List.of("known-artist"),
            "topGenres", List.of("pop")));
        TasteSnapshot prior = new TasteSnapshot(user, LocalDate.now().minusDays(1));
        prior.setPreferenceDataJson(priorJson);
        when(tasteSnapshotRepository.findFirstByUserAndSnapshotDateBeforeOrderBySnapshotDateDesc(user, LocalDate.now()))
            .thenReturn(Optional.of(prior));

        TasteProfile profile = service.getProfile(user);

        // 1 of 2 current artists ("new-artist") wasn't in the prior snapshot -> 50%.
        assertThat(profile.discoveryScore()).isEqualTo(50);
        assertThat(profile.discoveryScoreNote()).isNull();
    }

    @Test
    void listeningStyle_combinesGenreDiversityAndExplorationBuckets() {
        Artist onlyArtist = artistWithGenres("a1", "Only", "pop"); // genre diversity = 0 (low)
        Track obscureTrack = trackWithPopularity("t1", 5); // exploration index = 95 (high)
        stubTopItems(List.of(onlyArtist), List.of(obscureTrack));

        TasteProfile profile = service.getProfile(user);

        assertThat(profile.listeningStyle()).isEqualTo("Focused genre listener with adventurous taste");
    }

    @Test
    void listeningStyle_isNullWhenEitherInputIsNull() {
        stubTopItems(List.of(), List.of());

        TasteProfile profile = service.getProfile(user);

        assertThat(profile.listeningStyle()).isNull();
    }

    @Test
    void getProfile_doesNotDuplicateSnapshotIfOneAlreadyExistsToday() {
        stubTopItems(List.of(), List.of());
        TasteSnapshot existingToday = new TasteSnapshot(user, LocalDate.now());
        when(tasteSnapshotRepository.findByUserAndSnapshotDate(user, LocalDate.now()))
            .thenReturn(Optional.of(existingToday));

        service.getProfile(user);

        verify(tasteSnapshotRepository, never()).save(any(TasteSnapshot.class));
    }

    @Test
    void getProfile_createsSnapshotWhenNoneExistsToday() {
        stubTopItems(List.of(), List.of());

        service.getProfile(user);

        verify(tasteSnapshotRepository, times(1)).save(any(TasteSnapshot.class));
    }

    @Test
    void forceSnapshot_alwaysUpsertsRegardlessOfExistingSnapshot() {
        stubTopItems(List.of(), List.of());
        TasteSnapshot existingToday = new TasteSnapshot(user, LocalDate.now());
        when(tasteSnapshotRepository.findByUserAndSnapshotDate(user, LocalDate.now()))
            .thenReturn(Optional.of(existingToday));

        service.forceSnapshot(user);

        verify(tasteSnapshotRepository, times(1)).save(any(TasteSnapshot.class));
    }

    @Test
    void compareSnapshots_missingFromSnapshot_throwsNotFound() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 2, 1);
        when(tasteSnapshotRepository.findByUserAndSnapshotDate(user, to))
            .thenReturn(Optional.of(snapshotWithPreferences(to, List.of(), List.of())));

        assertThatThrownBy(() -> service.compareSnapshots(user, from, to))
            .isInstanceOf(ApiException.class);
    }

    @Test
    void compareSnapshots_missingToSnapshot_throwsNotFound() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 2, 1);
        when(tasteSnapshotRepository.findByUserAndSnapshotDate(user, from))
            .thenReturn(Optional.of(snapshotWithPreferences(from, List.of(), List.of())));

        assertThatThrownBy(() -> service.compareSnapshots(user, from, to))
            .isInstanceOf(ApiException.class);
    }

    @Test
    void compareSnapshots_computesScoreDeltas() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 2, 1);
        TasteSnapshot fromSnapshot = snapshotWithPreferences(from, List.of(), List.of());
        fromSnapshot.setGenreDiversityScore(40);
        fromSnapshot.setArtistDiversityScore(30);
        fromSnapshot.setDiscoveryScore(20);
        fromSnapshot.setFamiliarityScore(60);
        TasteSnapshot toSnapshot = snapshotWithPreferences(to, List.of(), List.of());
        toSnapshot.setGenreDiversityScore(55);
        toSnapshot.setArtistDiversityScore(25);
        toSnapshot.setDiscoveryScore(20);
        toSnapshot.setFamiliarityScore(70);
        when(tasteSnapshotRepository.findByUserAndSnapshotDate(user, from)).thenReturn(Optional.of(fromSnapshot));
        when(tasteSnapshotRepository.findByUserAndSnapshotDate(user, to)).thenReturn(Optional.of(toSnapshot));

        TasteComparisonDto result = service.compareSnapshots(user, from, to);

        assertThat(result.fromDate()).isEqualTo(from);
        assertThat(result.toDate()).isEqualTo(to);
        assertThat(result.genreDiversityScoreDelta()).isEqualTo(15);
        assertThat(result.artistDiversityScoreDelta()).isEqualTo(-5);
        assertThat(result.discoveryScoreDelta()).isEqualTo(0);
        assertThat(result.familiarityScoreDelta()).isEqualTo(10);
    }

    @Test
    void compareSnapshots_nullScoreOnEitherSide_resultsInNullDelta() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 2, 1);
        TasteSnapshot fromSnapshot = snapshotWithPreferences(from, List.of(), List.of());
        // discoveryScore left null, e.g. no prior snapshot existed when this one was captured.
        TasteSnapshot toSnapshot = snapshotWithPreferences(to, List.of(), List.of());
        toSnapshot.setDiscoveryScore(20);
        when(tasteSnapshotRepository.findByUserAndSnapshotDate(user, from)).thenReturn(Optional.of(fromSnapshot));
        when(tasteSnapshotRepository.findByUserAndSnapshotDate(user, to)).thenReturn(Optional.of(toSnapshot));

        TasteComparisonDto result = service.compareSnapshots(user, from, to);

        assertThat(result.discoveryScoreDelta()).isNull();
    }

    @Test
    void compareSnapshots_identifiesNewAndDroppedGenres() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 2, 1);
        TasteSnapshot fromSnapshot = snapshotWithPreferences(from, List.of(), List.of("pop", "rock"));
        TasteSnapshot toSnapshot = snapshotWithPreferences(to, List.of(), List.of("rock", "jazz"));
        when(tasteSnapshotRepository.findByUserAndSnapshotDate(user, from)).thenReturn(Optional.of(fromSnapshot));
        when(tasteSnapshotRepository.findByUserAndSnapshotDate(user, to)).thenReturn(Optional.of(toSnapshot));

        TasteComparisonDto result = service.compareSnapshots(user, from, to);

        assertThat(result.newGenres()).containsExactly("jazz");
        assertThat(result.droppedGenres()).containsExactly("pop");
    }

    @Test
    void compareSnapshots_resolvesNewAndDroppedArtistNamesViaArtistRepository() {
        LocalDate from = LocalDate.of(2026, 1, 1);
        LocalDate to = LocalDate.of(2026, 2, 1);
        TasteSnapshot fromSnapshot = snapshotWithPreferences(from, List.of("known-id"), List.of());
        TasteSnapshot toSnapshot = snapshotWithPreferences(to, List.of("new-id"), List.of());
        when(tasteSnapshotRepository.findByUserAndSnapshotDate(user, from)).thenReturn(Optional.of(fromSnapshot));
        when(tasteSnapshotRepository.findByUserAndSnapshotDate(user, to)).thenReturn(Optional.of(toSnapshot));
        when(artistRepository.findBySpotifyArtistIdIn(List.of("new-id"))).thenReturn(List.of(new Artist("new-id", "New Artist")));
        when(artistRepository.findBySpotifyArtistIdIn(List.of("known-id")))
            .thenReturn(List.of(new Artist("known-id", "Known Artist")));

        TasteComparisonDto result = service.compareSnapshots(user, from, to);

        assertThat(result.newArtistNames()).containsExactly("New Artist");
        assertThat(result.droppedArtistNames()).containsExactly("Known Artist");
    }

    private TasteSnapshot snapshotWithPreferences(LocalDate date, List<String> artistIds, List<String> genres) {
        TasteSnapshot snapshot = new TasteSnapshot(user, date);
        try {
            snapshot.setPreferenceDataJson(new ObjectMapper().writeValueAsString(
                java.util.Map.of("topArtistSpotifyIds", artistIds, "topGenres", genres)));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        return snapshot;
    }

    private void stubTopItems(List<Artist> artists, List<Track> tracks) {
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(artists);
        when(ingestionService.syncTopTracks(user, "medium_term")).thenReturn(tracks);
    }

    private Artist artistWithGenres(String spotifyId, String name, String... genreNames) {
        Artist artist = new Artist(spotifyId, name);
        Set<Genre> genres = new java.util.HashSet<>();
        for (String g : genreNames) {
            genres.add(new Genre(g, Genre.Source.SPOTIFY));
        }
        artist.setGenres(genres);
        return artist;
    }

    private Track trackWithPopularity(String spotifyId, int popularity) {
        Track track = new Track(spotifyId, "Title " + spotifyId, "Artist");
        track.setPopularity(popularity);
        return track;
    }
}
