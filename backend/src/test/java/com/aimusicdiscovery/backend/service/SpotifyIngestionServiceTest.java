package com.aimusicdiscovery.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import com.aimusicdiscovery.backend.entity.Artist;
import com.aimusicdiscovery.backend.entity.ListeningEvent;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.ArtistRepository;
import com.aimusicdiscovery.backend.repository.GenreRepository;
import com.aimusicdiscovery.backend.repository.ListeningEventRepository;
import com.aimusicdiscovery.backend.repository.PlaylistRepository;
import com.aimusicdiscovery.backend.repository.PlaylistTrackRepository;
import com.aimusicdiscovery.backend.repository.TrackRepository;
import com.aimusicdiscovery.backend.spotify.SpotifyApiClient;
import com.aimusicdiscovery.backend.spotify.dto.ExternalUrls;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyArtist;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyCursorPage;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyPage;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyRecentlyPlayedItem;
import com.aimusicdiscovery.backend.spotify.dto.SpotifySimplifiedArtist;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyTrack;

class SpotifyIngestionServiceTest {

    private SpotifyApiClient spotifyApiClient;
    private SpotifyTokenService spotifyTokenService;
    private ArtistRepository artistRepository;
    private GenreRepository genreRepository;
    private TrackRepository trackRepository;
    private ListeningEventRepository listeningEventRepository;
    private PlaylistRepository playlistRepository;
    private PlaylistTrackRepository playlistTrackRepository;
    private PlatformTransactionManager transactionManager;
    private SpotifyIngestionService service;
    private User user;

    @BeforeEach
    void setUp() {
        spotifyApiClient = mock(SpotifyApiClient.class);
        spotifyTokenService = mock(SpotifyTokenService.class);
        artistRepository = mock(ArtistRepository.class);
        genreRepository = mock(GenreRepository.class);
        trackRepository = mock(TrackRepository.class);
        listeningEventRepository = mock(ListeningEventRepository.class);
        playlistRepository = mock(PlaylistRepository.class);
        playlistTrackRepository = mock(PlaylistTrackRepository.class);
        transactionManager = mock(PlatformTransactionManager.class);

        service = new SpotifyIngestionService(
            spotifyApiClient, spotifyTokenService, artistRepository, genreRepository,
            trackRepository, listeningEventRepository, playlistRepository, playlistTrackRepository,
            transactionManager, null);
        // Plain unit test, no Spring context/AOP proxy - "self" would normally be
        // that proxy (see SpotifyIngestionService's class javadoc), so point it
        // back at the same real instance instead of leaving it null.
        org.springframework.test.util.ReflectionTestUtils.setField(service, "self", service);

        user = new User("spotify-user-1");
        user.setId(1L);
        when(spotifyTokenService.getValidAccessToken(user)).thenReturn("access-token");

        // Repositories: default to "not found" -> create path, unless overridden per test.
        when(trackRepository.findBySpotifyTrackId(anyString())).thenReturn(Optional.empty());
        when(trackRepository.save(any(Track.class))).thenAnswer(inv -> inv.getArgument(0));
        when(artistRepository.findBySpotifyArtistId(anyString())).thenReturn(Optional.empty());
        when(artistRepository.save(any(Artist.class))).thenAnswer(inv -> inv.getArgument(0));
        when(artistRepository.findBySpotifyArtistIdIn(anyList())).thenReturn(List.of());
    }

    @Test
    void syncTopTracks_secondSyncUpdatesExistingListeningEventInsteadOfDuplicating() {
        SpotifyTrack spotifyTrack = trackOf("t1", "Song One", "a1", "Artist One");
        when(spotifyApiClient.getTopTracks("access-token", "medium_term"))
            .thenReturn(new SpotifyPage<>(List.of(spotifyTrack), null, 1, 50, 0));

        Track persistedTrack = new Track("t1", "Song One", "Artist One");
        when(trackRepository.findBySpotifyTrackId("t1"))
            .thenReturn(Optional.empty())
            .thenReturn(Optional.of(persistedTrack));
        when(trackRepository.save(any(Track.class))).thenReturn(persistedTrack);

        ListeningEvent existing = new ListeningEvent(user, persistedTrack, Instant.now().minusSeconds(3600),
            ListeningEvent.Source.TOP_MEDIUM_TERM);
        when(listeningEventRepository.findByUserAndTrackAndSource(user, persistedTrack, "top_medium_term"))
            .thenReturn(Optional.empty())
            .thenReturn(Optional.of(existing));

        service.syncTopTracks(user, "medium_term");
        service.syncTopTracks(user, "medium_term");

        // First sync creates a new row; second sync updates the existing one in place.
        verify(listeningEventRepository, times(1)).save(any(ListeningEvent.class));
    }

    @Test
    void upsertTrack_concurrentInsertConflict_fallsBackToTheRowTheOtherRequestWrote() {
        // Simulates two concurrent requests upserting the same brand-new Spotify
        // track: findBySpotifyTrackId sees "not found" for both, but only one
        // insert can win at the DB level - the loser must adopt the winner's row
        // instead of retrying its own insert (see SpotifyIngestionService
        // .insertIfAbsent for why a plain in-JVM lock isn't the fix here).
        SpotifyTrack spotifyTrack = trackOf("t1", "Song One", "a1", "Artist One");
        Track winnerTrack = new Track("t1", "Song One", "Artist One");
        winnerTrack.setId(99L);

        when(trackRepository.findBySpotifyTrackId("t1"))
            .thenReturn(Optional.empty())
            .thenReturn(Optional.of(winnerTrack));
        when(trackRepository.save(any(Track.class))).thenAnswer(inv -> {
            Track track = inv.getArgument(0);
            if (track.getId() == null) {
                throw new DataIntegrityViolationException("duplicate key value violates unique constraint");
            }
            return track;
        });

        Track result = service.upsertTrack(spotifyTrack);

        assertThat(result.getId()).isEqualTo(99L);
        assertThat(result.getTitle()).isEqualTo("Song One");
    }

    @Test
    void syncRecentlyPlayed_sameExactPlayIsNotDuplicated() {
        Instant playedAt = Instant.parse("2026-07-13T01:00:00Z");
        SpotifyTrack spotifyTrack = trackOf("t2", "Song Two", "a2", "Artist Two");
        SpotifyRecentlyPlayedItem item = new SpotifyRecentlyPlayedItem(spotifyTrack, playedAt.toString());
        when(spotifyApiClient.getRecentlyPlayed("access-token"))
            .thenReturn(new SpotifyCursorPage<>(List.of(item), null));

        Track persistedTrack = new Track("t2", "Song Two", "Artist Two");
        when(trackRepository.findBySpotifyTrackId("t2"))
            .thenReturn(Optional.empty())
            .thenReturn(Optional.of(persistedTrack));
        when(trackRepository.save(any(Track.class))).thenReturn(persistedTrack);

        ListeningEvent existing = new ListeningEvent(user, persistedTrack, playedAt, ListeningEvent.Source.RECENTLY_PLAYED);
        when(listeningEventRepository.findByUserAndTrackAndPlayedAtAndSource(user, persistedTrack, playedAt, "recently_played"))
            .thenReturn(Optional.empty())
            .thenReturn(Optional.of(existing));

        service.syncRecentlyPlayed(user);
        service.syncRecentlyPlayed(user);

        verify(listeningEventRepository, times(1)).save(any(ListeningEvent.class));
    }

    @Test
    void backfillArtistGenres_onlyFetchesArtistsNotAlreadyKnown() {
        SpotifyTrack known = trackOf("t3", "Song Three", "a-known", "Known Artist");
        SpotifyTrack unknown = trackOf("t4", "Song Four", "a-unknown", "Unknown Artist");
        when(spotifyApiClient.getTopTracks("access-token", "short_term"))
            .thenReturn(new SpotifyPage<>(List.of(known, unknown), null, 2, 50, 0));

        Artist knownArtist = new Artist("a-known", "Known Artist");
        when(artistRepository.findBySpotifyArtistIdIn(anyList())).thenReturn(List.of(knownArtist));
        when(spotifyApiClient.getArtistsByIds(eq("access-token"), anyList()))
            .thenReturn(List.of(new SpotifyArtist("a-unknown", "Unknown Artist", List.of("indie"), 40, List.of(),
                new ExternalUrls("https://open.spotify.com/artist/a-unknown"))));

        service.syncTopTracks(user, "short_term");

        verify(spotifyApiClient).getArtistsByIds(eq("access-token"), eq(List.of("a-unknown")));
    }

    @Test
    void backfillArtistGenres_skipsCallEntirelyWhenAllArtistsAlreadyKnown() {
        SpotifyTrack known = trackOf("t5", "Song Five", "a-known", "Known Artist");
        when(spotifyApiClient.getTopTracks("access-token", "long_term"))
            .thenReturn(new SpotifyPage<>(List.of(known), null, 1, 50, 0));

        Artist knownArtist = new Artist("a-known", "Known Artist");
        when(artistRepository.findBySpotifyArtistIdIn(anyList())).thenReturn(List.of(knownArtist));

        service.syncTopTracks(user, "long_term");

        verify(spotifyApiClient, never()).getArtistsByIds(anyString(), anyList());
    }

    private SpotifyTrack trackOf(String trackId, String title, String artistId, String artistName) {
        return new SpotifyTrack(
            trackId, title, List.of(new SpotifySimplifiedArtist(artistId, artistName)),
            null, 50, 200000, false, null,
            new ExternalUrls("https://open.spotify.com/track/" + trackId));
    }
}
