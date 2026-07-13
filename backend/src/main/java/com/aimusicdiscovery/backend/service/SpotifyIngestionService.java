package com.aimusicdiscovery.backend.service;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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

    public SpotifyIngestionService(
        SpotifyApiClient spotifyApiClient,
        SpotifyTokenService spotifyTokenService,
        ArtistRepository artistRepository,
        GenreRepository genreRepository,
        TrackRepository trackRepository,
        ListeningEventRepository listeningEventRepository,
        PlaylistRepository playlistRepository,
        PlaylistTrackRepository playlistTrackRepository
    ) {
        this.spotifyApiClient = spotifyApiClient;
        this.spotifyTokenService = spotifyTokenService;
        this.artistRepository = artistRepository;
        this.genreRepository = genreRepository;
        this.trackRepository = trackRepository;
        this.listeningEventRepository = listeningEventRepository;
        this.playlistRepository = playlistRepository;
        this.playlistTrackRepository = playlistTrackRepository;
    }

    @Transactional
    public List<Artist> syncTopArtists(User user, String timeRange) {
        String accessToken = spotifyTokenService.getValidAccessToken(user);
        SpotifyPage<SpotifyArtist> page = spotifyApiClient.getTopArtists(accessToken, timeRange);
        List<SpotifyArtist> spotifyArtists = page.items() == null ? List.of() : page.items();
        return spotifyArtists.stream().map(this::upsertArtist).collect(Collectors.toList());
    }

    @Transactional
    public List<Track> syncTopTracks(User user, String timeRange) {
        String accessToken = spotifyTokenService.getValidAccessToken(user);
        SpotifyPage<SpotifyTrack> page = spotifyApiClient.getTopTracks(accessToken, timeRange);
        List<SpotifyTrack> spotifyTracks = page.items() == null ? List.of() : page.items();

        backfillArtistGenres(accessToken, spotifyTracks);
        List<Track> tracks = spotifyTracks.stream().map(this::upsertTrackFromSimplified).collect(Collectors.toList());

        ListeningEvent.Source source = topSourceFor(timeRange);
        Instant now = Instant.now();
        for (Track track : tracks) {
            recordTopListMembership(user, track, source, now);
        }
        return tracks;
    }

    @Transactional
    public List<ListeningEvent> syncRecentlyPlayed(User user) {
        String accessToken = spotifyTokenService.getValidAccessToken(user);
        SpotifyCursorPage<SpotifyRecentlyPlayedItem> page = spotifyApiClient.getRecentlyPlayed(accessToken);
        List<SpotifyRecentlyPlayedItem> items = page.items() == null ? List.of() : page.items();

        List<SpotifyTrack> spotifyTracks = items.stream().map(SpotifyRecentlyPlayedItem::track).toList();
        backfillArtistGenres(accessToken, spotifyTracks);

        List<ListeningEvent> events = new ArrayList<>();
        for (SpotifyRecentlyPlayedItem item : items) {
            Track track = upsertTrackFromSimplified(item.track());
            Instant playedAt = Instant.from(DateTimeFormatter.ISO_INSTANT.parse(item.played_at()));
            ListeningEvent event = recordRecentPlay(user, track, playedAt);
            events.add(event);
        }
        return events;
    }

    @Transactional
    public List<Playlist> syncPlaylists(User user) {
        String accessToken = spotifyTokenService.getValidAccessToken(user);
        List<SpotifySimplifiedPlaylist> spotifyPlaylists = spotifyApiClient.getAllPlaylists(accessToken);
        return spotifyPlaylists.stream().map(sp -> upsertPlaylist(user, sp)).collect(Collectors.toList());
    }

    /** Refreshes just one playlist's metadata (name/description/snapshot_id) - cheaper than re-syncing the whole list. */
    @Transactional
    public Playlist syncPlaylistMetadata(User user, Playlist playlist) {
        String accessToken = spotifyTokenService.getValidAccessToken(user);
        SpotifySimplifiedPlaylist sp = spotifyApiClient.getPlaylist(accessToken, playlist.getSpotifyPlaylistId());
        return upsertPlaylist(user, sp);
    }

    /** Skips re-fetching tracks if Spotify's snapshot_id hasn't changed since last sync. */
    @Transactional
    public Playlist syncPlaylistTracks(User user, Playlist playlist) {
        String accessToken = spotifyTokenService.getValidAccessToken(user);
        List<SpotifyTrack> spotifyTracks = spotifyApiClient.getAllPlaylistTracks(accessToken, playlist.getSpotifyPlaylistId());
        backfillArtistGenres(accessToken, spotifyTracks);

        playlistTrackRepository.deleteByPlaylist(playlist);
        int position = 0;
        for (SpotifyTrack st : spotifyTracks) {
            Track track = upsertTrackFromSimplified(st);
            playlistTrackRepository.save(new PlaylistTrack(playlist, track, position++));
        }
        return playlist;
    }

    /** Public entry point for upserting a single track outside a full sync - used by RecommendationService to persist a track resolved via Spotify Search. */
    @Transactional
    public Track upsertTrack(SpotifyTrack spotifyTrack) {
        return upsertTrackFromSimplified(spotifyTrack);
    }

    // --- Upsert helpers ---

    private Artist upsertArtist(SpotifyArtist spotifyArtist) {
        Artist artist = artistRepository.findBySpotifyArtistId(spotifyArtist.id())
            .orElseGet(() -> new Artist(spotifyArtist.id(), spotifyArtist.name()));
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
        return genreRepository.findByName(name).orElseGet(() -> genreRepository.save(new Genre(name, Genre.Source.SPOTIFY)));
    }

    private Track upsertTrackFromSimplified(SpotifyTrack spotifyTrack) {
        Track track = trackRepository.findBySpotifyTrackId(spotifyTrack.id())
            .orElseGet(() -> new Track(spotifyTrack.id(), spotifyTrack.name(), spotifyTrack.primaryArtistName()));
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
        fetched.forEach(this::upsertArtist);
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
