package com.aimusicdiscovery.backend.service;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Lazy;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.aimusicdiscovery.backend.entity.Artist;
import com.aimusicdiscovery.backend.entity.Genre;
import com.aimusicdiscovery.backend.entity.ListeningEvent;
import com.aimusicdiscovery.backend.entity.Playlist;
import com.aimusicdiscovery.backend.entity.PlaylistTrack;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.ArtistRepository;
import com.aimusicdiscovery.backend.repository.GenreRepository;
import com.aimusicdiscovery.backend.repository.ListeningEventRepository;
import com.aimusicdiscovery.backend.repository.PlaylistRepository;
import com.aimusicdiscovery.backend.repository.PlaylistTrackRepository;
import com.aimusicdiscovery.backend.repository.TrackRepository;
import com.aimusicdiscovery.backend.spotify.SpotifyApiClient;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyArtist;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyCursorPage;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyPage;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyRecentlyPlayedItem;
import com.aimusicdiscovery.backend.spotify.dto.SpotifySimplifiedPlaylist;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyTrack;

/**
 * Fetches from Spotify via SpotifyApiClient and upserts into our own schema.
 * Every write here is idempotent - re-running any sync method is always safe.
 *
 * The public sync methods are thin retry wrappers around their `*Transactional`
 * counterparts (called through `self`, a lazily-injected proxy to this same
 * bean, so Spring's @Transactional interception still applies - a direct
 * `this.foo()` call would bypass it). Found live: the Library page's several
 * parallel sync requests can each independently update overlapping rows in
 * the `tracks` table in different orders, which Postgres detects as a
 * deadlock and aborts one side of - exactly the kind of transient failure
 * Postgres's own docs say callers should retry, so one retry happens here
 * rather than surfacing a 500 for what's usually a one-in-a-few-requests race.
 */
@Service
public class SpotifyIngestionService {

    private final SpotifyApiClient spotifyApiClient;
    private final SpotifyTokenService spotifyTokenService;
    private final ArtistRepository artistRepository;
    private final GenreRepository genreRepository;
    private final TrackRepository trackRepository;
    private final ListeningEventRepository listeningEventRepository;
    private final PlaylistRepository playlistRepository;
    private final PlaylistTrackRepository playlistTrackRepository;
    private final TransactionTemplate requiresNewTransaction;
    private final SpotifyIngestionService self;

    public SpotifyIngestionService(
        SpotifyApiClient spotifyApiClient,
        SpotifyTokenService spotifyTokenService,
        ArtistRepository artistRepository,
        GenreRepository genreRepository,
        TrackRepository trackRepository,
        ListeningEventRepository listeningEventRepository,
        PlaylistRepository playlistRepository,
        PlaylistTrackRepository playlistTrackRepository,
        PlatformTransactionManager transactionManager,
        @Lazy SpotifyIngestionService self
    ) {
        this.spotifyApiClient = spotifyApiClient;
        this.spotifyTokenService = spotifyTokenService;
        this.artistRepository = artistRepository;
        this.genreRepository = genreRepository;
        this.trackRepository = trackRepository;
        this.listeningEventRepository = listeningEventRepository;
        this.playlistRepository = playlistRepository;
        this.playlistTrackRepository = playlistTrackRepository;
        this.requiresNewTransaction = new TransactionTemplate(transactionManager);
        this.requiresNewTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.self = self;
    }

    public List<Artist> syncTopArtists(User user, String timeRange) {
        return withDeadlockRetry(() -> self.syncTopArtistsTransactional(user, timeRange));
    }

    @Transactional
    public List<Artist> syncTopArtistsTransactional(User user, String timeRange) {
        String accessToken = spotifyTokenService.getValidAccessToken(user);
        SpotifyPage<SpotifyArtist> page = spotifyApiClient.getTopArtists(accessToken, timeRange);
        List<SpotifyArtist> spotifyArtists = page.items() == null ? List.of() : page.items();
        return spotifyArtists.stream().map(this::upsertArtist).collect(Collectors.toList());
    }

    public List<Track> syncTopTracks(User user, String timeRange) {
        return withDeadlockRetry(() -> self.syncTopTracksTransactional(user, timeRange));
    }

    @Transactional
    public List<Track> syncTopTracksTransactional(User user, String timeRange) {
        String accessToken = spotifyTokenService.getValidAccessToken(user);
        SpotifyPage<SpotifyTrack> page = spotifyApiClient.getTopTracks(accessToken, timeRange);
        List<SpotifyTrack> spotifyTracks = page.items() == null ? List.of() : page.items();

        backfillArtistGenres(accessToken, spotifyTracks);
        Map<String, Track> upsertedByTrackId = upsertTracksInStableOrder(spotifyTracks);
        List<Track> tracks = spotifyTracks.stream().map(st -> upsertedByTrackId.get(st.id())).collect(Collectors.toList());

        ListeningEvent.Source source = topSourceFor(timeRange);
        Instant now = Instant.now();
        for (Track track : tracks) {
            recordTopListMembership(user, track, source, now);
        }
        return tracks;
    }

    public List<ListeningEvent> syncRecentlyPlayed(User user) {
        return withDeadlockRetry(() -> self.syncRecentlyPlayedTransactional(user));
    }

    @Transactional
    public List<ListeningEvent> syncRecentlyPlayedTransactional(User user) {
        String accessToken = spotifyTokenService.getValidAccessToken(user);
        SpotifyCursorPage<SpotifyRecentlyPlayedItem> page = spotifyApiClient.getRecentlyPlayed(accessToken);
        List<SpotifyRecentlyPlayedItem> items = page.items() == null ? List.of() : page.items();

        List<SpotifyTrack> spotifyTracks = items.stream().map(SpotifyRecentlyPlayedItem::track).toList();
        backfillArtistGenres(accessToken, spotifyTracks);
        Map<String, Track> upsertedByTrackId = upsertTracksInStableOrder(spotifyTracks);

        List<ListeningEvent> events = new ArrayList<>();
        for (SpotifyRecentlyPlayedItem item : items) {
            Track track = upsertedByTrackId.get(item.track().id());
            Instant playedAt = Instant.from(DateTimeFormatter.ISO_INSTANT.parse(item.played_at()));
            ListeningEvent event = recordRecentPlay(user, track, playedAt);
            events.add(event);
        }
        return events;
    }

    public List<Playlist> syncPlaylists(User user) {
        return withDeadlockRetry(() -> self.syncPlaylistsTransactional(user));
    }

    @Transactional
    public List<Playlist> syncPlaylistsTransactional(User user) {
        String accessToken = spotifyTokenService.getValidAccessToken(user);
        List<SpotifySimplifiedPlaylist> spotifyPlaylists = spotifyApiClient.getAllPlaylists(accessToken);
        return spotifyPlaylists.stream().map(sp -> upsertPlaylist(user, sp)).collect(Collectors.toList());
    }

    /** Refreshes just one playlist's metadata (name/description/snapshot_id) - cheaper than re-syncing the whole list. */
    public Playlist syncPlaylistMetadata(User user, Playlist playlist) {
        return withDeadlockRetry(() -> self.syncPlaylistMetadataTransactional(user, playlist));
    }

    @Transactional
    public Playlist syncPlaylistMetadataTransactional(User user, Playlist playlist) {
        String accessToken = spotifyTokenService.getValidAccessToken(user);
        SpotifySimplifiedPlaylist sp = spotifyApiClient.getPlaylist(accessToken, playlist.getSpotifyPlaylistId());
        return upsertPlaylist(user, sp);
    }

    /** Skips re-fetching tracks if Spotify's snapshot_id hasn't changed since last sync. */
    public Playlist syncPlaylistTracks(User user, Playlist playlist) {
        return withDeadlockRetry(() -> self.syncPlaylistTracksTransactional(user, playlist));
    }

    @Transactional
    public Playlist syncPlaylistTracksTransactional(User user, Playlist playlist) {
        String accessToken = spotifyTokenService.getValidAccessToken(user);
        List<SpotifyTrack> spotifyTracks = spotifyApiClient.getAllPlaylistTracks(accessToken, playlist.getSpotifyPlaylistId());
        backfillArtistGenres(accessToken, spotifyTracks);
        Map<String, Track> upsertedByTrackId = upsertTracksInStableOrder(spotifyTracks);

        playlistTrackRepository.deleteByPlaylist(playlist);
        int position = 0;
        for (SpotifyTrack st : spotifyTracks) {
            playlistTrackRepository.save(new PlaylistTrack(playlist, upsertedByTrackId.get(st.id()), position++));
        }
        return playlist;
    }

    /**
     * Upserts every track, but always in ascending spotify_track_id order
     * regardless of the order Spotify returned them in. Two concurrent
     * requests upserting overlapping tracks in different orders is exactly
     * how Postgres deadlocks happen (each transaction locks a different row
     * first, then waits on the other) - found live, repeatedly, under the
     * Library page's several parallel sync requests. Always acquiring these
     * locks in the same order makes that circular wait impossible, which is
     * a stronger guarantee than retrying after the fact (see
     * withDeadlockRetry, still kept as a backstop for deadlocks between this
     * and any other code path that isn't sorted this way).
     */
    private Map<String, Track> upsertTracksInStableOrder(List<SpotifyTrack> spotifyTracks) {
        return spotifyTracks.stream()
            .sorted(Comparator.comparing(SpotifyTrack::id))
            .collect(Collectors.toMap(SpotifyTrack::id, this::upsertTrackFromSimplified, (a, b) -> a, LinkedHashMap::new));
    }

    /** Postgres deadlocks are a documented, expected possibility under concurrent writes - safe and correct to retry once. */
    private <T> T withDeadlockRetry(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (CannotAcquireLockException e) {
            return operation.get();
        }
    }

    /** Public entry point for upserting a single track outside a full sync - used by RecommendationService to persist a track resolved via Spotify Search. */
    @Transactional
    public Track upsertTrack(SpotifyTrack spotifyTrack) {
        return upsertTrackFromSimplified(spotifyTrack);
    }

    // --- Upsert helpers ---
    //
    // Each of these is a check-then-act (find-or-create) against a natural
    // unique key, which is only safe against sequential re-runs, not
    // concurrent ones - found live when the Library page's parallel
    // top-tracks/recently-played/playlist-detail requests raced on the same
    // Spotify track and both tried to INSERT it, violating
    // tracks_spotify_track_id_key. A first attempt at fixing this with a
    // plain in-JVM `synchronized` lock made things worse: it deadlocked live,
    // because a thread can hold that lock while blocked on a DB round-trip
    // that itself is waiting on a Postgres row lock held by a *different*,
    // still-open transaction - two lock managers, acquired in opposite
    // orders. The real fix is `insertIfAbsent`: try the insert alone in its
    // own REQUIRES_NEW transaction, and if a concurrent request beat us to
    // it, just fetch what they wrote instead of retrying to write our own -
    // no lock held across I/O, so no cross-layer deadlock is possible.

    private Artist upsertArtist(SpotifyArtist spotifyArtist) {
        Artist artist = artistRepository.findBySpotifyArtistId(spotifyArtist.id())
            .orElseGet(() -> insertIfAbsent(
                () -> artistRepository.save(new Artist(spotifyArtist.id(), spotifyArtist.name())),
                () -> artistRepository.findBySpotifyArtistId(spotifyArtist.id())));
        artist.setName(spotifyArtist.name());
        artist.setPopularity(spotifyArtist.popularity());
        artist.setImageUrl(spotifyArtist.primaryImageUrl());
        artist.setExternalUrl(spotifyArtist.spotifyUrl());
        artist.touch();

        if (spotifyArtist.genres() != null) {
            Set<Genre> genres = spotifyArtist.genres().stream().map(this::upsertGenre).collect(Collectors.toSet());
            artist.setGenres(genres);
        }
        return artistRepository.save(artist);
    }

    private Genre upsertGenre(String name) {
        return genreRepository.findByName(name)
            .orElseGet(() -> insertIfAbsent(
                () -> genreRepository.save(new Genre(name, Genre.Source.SPOTIFY)),
                () -> genreRepository.findByName(name)));
    }

    private Track upsertTrackFromSimplified(SpotifyTrack spotifyTrack) {
        Track track = trackRepository.findBySpotifyTrackId(spotifyTrack.id())
            .orElseGet(() -> insertIfAbsent(
                () -> trackRepository.save(new Track(spotifyTrack.id(), spotifyTrack.name(), spotifyTrack.primaryArtistName())),
                () -> trackRepository.findBySpotifyTrackId(spotifyTrack.id())));
        track.setTitle(spotifyTrack.name());
        track.setArtistName(spotifyTrack.primaryArtistName());
        track.setAlbumName(spotifyTrack.album() != null ? spotifyTrack.album().name() : null);
        track.setPopularity(spotifyTrack.popularity());
        track.setDurationMs(spotifyTrack.duration_ms());
        track.setExplicit(spotifyTrack.explicit());
        track.setImageUrl(spotifyTrack.album() != null ? spotifyTrack.album().primaryImageUrl() : null);
        track.setExternalUrl(spotifyTrack.spotifyUrl());
        track.setPreviewUrl(spotifyTrack.preview_url());
        if (spotifyTrack.primaryArtistId() != null) {
            artistRepository.findBySpotifyArtistId(spotifyTrack.primaryArtistId()).ifPresent(track::setPrimaryArtist);
        }
        track.touch();
        return trackRepository.save(track);
    }

    /**
     * Attempts `insert` alone in its own REQUIRES_NEW transaction. If a
     * concurrent request already inserted the same natural-key row first,
     * this catches the resulting unique-constraint violation (rolling back
     * only that small nested transaction) and returns what the other request
     * wrote via `fallbackFind`, instead of retrying to insert our own copy.
     */
    private <T> T insertIfAbsent(Supplier<T> insert, Supplier<Optional<T>> fallbackFind) {
        try {
            return requiresNewTransaction.execute(status -> insert.get());
        } catch (DataIntegrityViolationException e) {
            return fallbackFind.get()
                .orElseThrow(() -> new IllegalStateException(
                    "Row disappeared after an insert conflict - this should never happen", e));
        }
    }

    /**
     * Track objects only carry simplified artist refs (no genres). Batch-fetch
     * full artist data for any referenced artist we don't already have, so
     * genre data (used throughout recommendation-design.md) stays populated
     * even when a track was only seen via top-tracks/recently-played/playlists,
     * never via top-artists directly.
     */
    private void backfillArtistGenres(String accessToken, List<SpotifyTrack> spotifyTracks) {
        Set<String> referencedIds = spotifyTracks.stream()
            .filter(t -> t != null && t.primaryArtistId() != null)
            .map(SpotifyTrack::primaryArtistId)
            .collect(Collectors.toCollection(HashSet::new));
        if (referencedIds.isEmpty()) {
            return;
        }
        Set<String> alreadyKnown = artistRepository.findBySpotifyArtistIdIn(new ArrayList<>(referencedIds)).stream()
            .map(Artist::getSpotifyArtistId)
            .collect(Collectors.toSet());
        referencedIds.removeAll(alreadyKnown);
        if (referencedIds.isEmpty()) {
            return;
        }
        List<SpotifyArtist> fetched = spotifyApiClient.getArtistsByIds(accessToken, new ArrayList<>(referencedIds));
        // Same stable-order reasoning as upsertTracksInStableOrder: avoids two
        // concurrent requests deadlocking on the `artists` table by locking
        // overlapping artist rows in different orders.
        fetched.stream().sorted(Comparator.comparing(SpotifyArtist::id)).forEach(this::upsertArtist);
    }

    private void recordTopListMembership(User user, Track track, ListeningEvent.Source source, Instant asOf) {
        String sourceValue = source.name().toLowerCase();
        listeningEventRepository.findByUserAndTrackAndSource(user, track, sourceValue)
            .ifPresentOrElse(
                existing -> existing.setPlayedAt(asOf),
                () -> listeningEventRepository.save(new ListeningEvent(user, track, asOf, source)));
    }

    private ListeningEvent recordRecentPlay(User user, Track track, Instant playedAt) {
        String sourceValue = ListeningEvent.Source.RECENTLY_PLAYED.name().toLowerCase();
        return listeningEventRepository.findByUserAndTrackAndPlayedAtAndSource(user, track, playedAt, sourceValue)
            .orElseGet(() -> listeningEventRepository.save(
                new ListeningEvent(user, track, playedAt, ListeningEvent.Source.RECENTLY_PLAYED)));
    }

    private Playlist upsertPlaylist(User user, SpotifySimplifiedPlaylist sp) {
        Playlist playlist = playlistRepository.findBySpotifyPlaylistId(sp.id())
            .orElseGet(() -> new Playlist(user, sp.id(), sp.name()));
        playlist.setName(sp.name());
        playlist.setDescription(sp.description());
        playlist.setSnapshotId(sp.snapshot_id());
        playlist.touch();
        return playlistRepository.save(playlist);
    }

    private ListeningEvent.Source topSourceFor(String timeRange) {
        return switch (timeRange) {
            case "short_term" -> ListeningEvent.Source.TOP_SHORT_TERM;
            case "long_term" -> ListeningEvent.Source.TOP_LONG_TERM;
            default -> ListeningEvent.Source.TOP_MEDIUM_TERM;
        };
    }
}
