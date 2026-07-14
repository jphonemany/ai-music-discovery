package com.aimusicdiscovery.backend.spotify;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import com.aimusicdiscovery.backend.spotify.dto.SpotifyAddItemsRequest;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyArtist;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyArtistsBatchResponse;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyCreatePlaylistRequest;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyCursorPage;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyPage;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyPlaylistCreated;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyPlaylistPlayableItem;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyPlaylistTrackItem;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyRecentlyPlayedItem;
import com.aimusicdiscovery.backend.spotify.dto.SpotifySearchResponse;
import com.aimusicdiscovery.backend.spotify.dto.SpotifySimplifiedPlaylist;
import com.aimusicdiscovery.backend.spotify.dto.SpotifySnapshotResponse;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyTrack;
import com.aimusicdiscovery.backend.web.error.ApiException;

/**
 * Data endpoints on api.spotify.com/v1 (as opposed to SpotifyAuthClient, which
 * only handles the OAuth token exchange/refresh and the /me profile lookup).
 *
 * Rate-limit handling: a 429 is retried exactly once if Spotify's Retry-After
 * is short (<= RETRY_THRESHOLD_SECONDS); otherwise it's surfaced as the
 * documented SPOTIFY_RATE_LIMITED error (see docs/api-contract.md) rather than
 * blocking the request thread on an unbounded wait.
 */
@Component
public class SpotifyApiClient {

    private static final Logger log = LoggerFactory.getLogger(SpotifyApiClient.class);

    private static final long RETRY_THRESHOLD_SECONDS = 5;
    private static final int MAX_PAGES = 40; // safety cap: 40 * 50 = 2000 items, generous for a personal library

    private final RestClient apiClient;

    public SpotifyApiClient(RestClient spotifyApiRestClient) {
        this.apiClient = spotifyApiRestClient;
    }

    /**
     * Spotify returns 403 Forbidden (not an empty 200) when it has no
     * listening-affinity data to compute top items from - e.g. a new account,
     * or one with too little recent activity. Verified against a real account
     * during Stage 4 development: /me/playlists and /me/player/recently-played
     * both succeeded (the latter with an empty result) while this endpoint 403'd,
     * confirming it's a data-availability response, not an auth/scope problem.
     * Treated as "no top items yet" rather than an error.
     */
    // Capped at 10 per section (top artists/tracks/recently-played) rather
    // than Spotify's max of 50 - each item fetched here also triggers a
    // genre-backfill lookup and DB upsert, so a smaller page keeps a single
    // Library page load lightweight rather than syncing 50 items across 3
    // sections (150 rows) on every visit.
    private static final int LIBRARY_SECTION_LIMIT = 10;

    public SpotifyPage<SpotifyArtist> getTopArtists(String accessToken, String timeRange) {
        String uri = "/me/top/artists?time_range=" + timeRange + "&limit=" + LIBRARY_SECTION_LIMIT;
        try {
            return get(uri, accessToken, new ParameterizedTypeReference<>() {});
        } catch (ApiException e) {
            if (e.getStatus() == HttpStatus.FORBIDDEN) {
                return new SpotifyPage<>(List.of(), null, 0, LIBRARY_SECTION_LIMIT, 0);
            }
            throw e;
        }
    }

    /** See getTopArtists - same "no affinity data yet" 403 handling. */
    public SpotifyPage<SpotifyTrack> getTopTracks(String accessToken, String timeRange) {
        String uri = "/me/top/tracks?time_range=" + timeRange + "&limit=" + LIBRARY_SECTION_LIMIT;
        try {
            return get(uri, accessToken, new ParameterizedTypeReference<>() {});
        } catch (ApiException e) {
            if (e.getStatus() == HttpStatus.FORBIDDEN) {
                return new SpotifyPage<>(List.of(), null, 0, LIBRARY_SECTION_LIMIT, 0);
            }
            throw e;
        }
    }

    /** Spotify caps this at the 50 most recent plays total, but we only pull the last 10 here (see LIBRARY_SECTION_LIMIT). */
    public SpotifyCursorPage<SpotifyRecentlyPlayedItem> getRecentlyPlayed(String accessToken) {
        String uri = "/me/player/recently-played?limit=" + LIBRARY_SECTION_LIMIT;
        return get(uri, accessToken, new ParameterizedTypeReference<>() {});
    }

    /** Lightweight single-playlist metadata lookup (just enough to check snapshot_id), not the full playlist+tracks payload. */
    public SpotifySimplifiedPlaylist getPlaylist(String accessToken, String playlistId) {
        String uri = "/playlists/" + playlistId + "?fields=id,name,description,snapshot_id";
        return get(uri, accessToken, new ParameterizedTypeReference<>() {});
    }

    /** Follows pagination across the user's full playlist list, up to the safety cap. */
    public List<SpotifySimplifiedPlaylist> getAllPlaylists(String accessToken) {
        List<SpotifySimplifiedPlaylist> all = new ArrayList<>();
        String uri = "/me/playlists?limit=50";
        int pages = 0;
        while (uri != null && pages++ < MAX_PAGES) {
            SpotifyPage<SpotifySimplifiedPlaylist> page =
                get(uri, accessToken, new ParameterizedTypeReference<SpotifyPage<SpotifySimplifiedPlaylist>>() {});
            if (page.items() != null) {
                all.addAll(page.items());
            }
            uri = page.next();
        }
        return all;
    }

    /**
     * Follows pagination across all tracks in one playlist, up to the safety cap.
     * Skips removed/local tracks and podcast episodes (playlists can hold both).
     * Reads from the dedicated GET /playlists/{id}/items endpoint - the read
     * counterpart of the POST /playlists/{id}/items rename already documented
     * in spotify-api-assessment.md (the old .../tracks paths for both read and
     * write are deprecated). Found live: an earlier attempt at reading tracks
     * via the embedded `items` field on GET /playlists/{id} (with our own
     * offset param) silently ignored the offset and kept re-returning the
     * same first page, which - combined with the size()==100 "page is full,
     * keep going" check below - ran all the way to MAX_PAGES and wrote 4000
     * duplicate rows for a real ~100-track playlist. The `seenTrackIds` guard
     * stays as a backstop against that same failure mode recurring for any
     * other reason.
     */
    public List<SpotifyTrack> getAllPlaylistTracks(String accessToken, String playlistId) {
        List<SpotifyTrack> all = new ArrayList<>();
        Set<String> seenTrackIds = new HashSet<>();
        int offset = 0;
        int pages = 0;
        while (pages++ < MAX_PAGES) {
            String uri = "/playlists/" + playlistId + "/items?limit=100&offset=" + offset;
            SpotifyPage<SpotifyPlaylistTrackItem> page =
                get(uri, accessToken, new ParameterizedTypeReference<SpotifyPage<SpotifyPlaylistTrackItem>>() {});
            if (page == null || page.items() == null || page.items().isEmpty()) {
                break;
            }
            boolean allAlreadySeen = page.items().stream()
                .map(SpotifyPlaylistTrackItem::item)
                .filter(item -> item != null && item.id() != null)
                .allMatch(item -> seenTrackIds.contains(item.id()));
            if (allAlreadySeen) {
                log.warn("getAllPlaylistTracks: page at offset {} for playlist {} returned only "
                    + "already-seen tracks - pagination isn't advancing, stopping early", offset, playlistId);
                break;
            }
            page.items().stream()
                .map(SpotifyPlaylistTrackItem::item)
                .filter(item -> item != null && item.id() != null)
                .forEach(item -> seenTrackIds.add(item.id()));
            page.items().stream()
                .map(SpotifyPlaylistTrackItem::item)
                .filter(item -> item != null && item.id() != null && item.isTrack())
                .map(SpotifyPlaylistPlayableItem::toTrack)
                .forEach(all::add);
            if (page.items().size() < 100) {
                break;
            }
            offset += 100;
        }
        return all;
    }

    /**
     * Batch artist lookup (max 50 ids per Spotify's limit) - used to backfill
     * genres/popularity/images for artists we've only seen via the simplified
     * artist object nested in tracks (top-tracks, recently-played, playlists).
     *
     * Confirmed during Stage 4 development against a real account: this
     * endpoint is marked "Deprecated" in Spotify's current docs and actively
     * returns 403 for this app, not just a someday-removal notice. Since
     * Spotify genre data was always documented as supplementary (Last.fm is
     * the primary similarity/genre source - see docs/spotify-api-assessment.md),
     * this degrades to "no backfill available" per batch rather than failing
     * the whole sync.
     */
    public List<SpotifyArtist> getArtistsByIds(String accessToken, List<String> ids) {
        List<SpotifyArtist> result = new ArrayList<>();
        for (int i = 0; i < ids.size(); i += 50) {
            List<String> batch = ids.subList(i, Math.min(i + 50, ids.size()));
            String uri = "/artists?ids=" + String.join(",", batch);
            try {
                SpotifyArtistsBatchResponse response =
                    get(uri, accessToken, new ParameterizedTypeReference<SpotifyArtistsBatchResponse>() {});
                if (response.artists() != null) {
                    response.artists().stream().filter(a -> a != null).forEach(result::add);
                }
            } catch (ApiException e) {
                if (e.getStatus() != HttpStatus.FORBIDDEN) {
                    throw e;
                }
                log.info("GET /v1/artists (batch of {}) returned 403 - deprecated/blocked for this app, "
                    + "skipping genre backfill for this batch", batch.size());
            }
        }
        return result;
    }

    /**
     * Resolves a Last.fm-sourced candidate artist name to an actual Spotify
     * track via Search (Get Artist's Top Tracks is deprecated, confirmed
     * during Stage 6 - Search is not, so this is the safe path). Returns the
     * single most relevant track match, or empty if Spotify has nothing under
     * that artist name.
     */
    public Optional<SpotifyTrack> searchTrackByArtist(String accessToken, String artistName) {
        // No .encode() here: apiClient.get().uri(String) expands the string as a
        // URI template and percent-encodes it itself, so pre-encoding produces
        // double-encoded characters (e.g. a literal quote ends up as %2522
        // instead of %22) - the same class of bug hit with query params in
        // Stage 3, recurring here since this is the first search-style query
        // with characters that actually need encoding.
        String uri = UriComponentsBuilder.fromUriString("/search")
            .queryParam("q", "artist:\"" + artistName + "\"")
            .queryParam("type", "track")
            .queryParam("limit", 1)
            .build()
            .toUriString();
        SpotifySearchResponse response = get(uri, accessToken, new ParameterizedTypeReference<>() {});
        if (response.tracks() == null || response.tracks().items() == null || response.tracks().items().isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(response.tracks().items().get(0));
    }

    /**
     * Creates a private playlist owned by the current user (Stage 9, api-contract.md
     * §7). Verified live against current docs: `POST /v1/me/playlists`, not the
     * deprecated `/v1/users/{user_id}/playlists` path - no need to know the
     * user's Spotify user ID at all. Always private (`public=false`); the user
     * can change visibility themselves in Spotify afterward.
     */
    public SpotifyPlaylistCreated createPlaylist(String accessToken, String name, String description) {
        SpotifyCreatePlaylistRequest body = new SpotifyCreatePlaylistRequest(name, description, false);
        return post("/me/playlists", accessToken, body, new ParameterizedTypeReference<>() {});
    }

    /**
     * Verified live against current docs: `POST /v1/playlists/{id}/items`, not
     * the deprecated `/tracks` path (both looked plausible; only the live docs
     * disambiguate which is current). Max 100 URIs per Spotify's limit - not
     * paginated here since a single generated playlist is well under that.
     */
    public String addTracksToPlaylist(String accessToken, String playlistId, List<String> trackUris) {
        SpotifyAddItemsRequest body = new SpotifyAddItemsRequest(trackUris);
        SpotifySnapshotResponse response = post(
            "/playlists/" + playlistId + "/items", accessToken, body, new ParameterizedTypeReference<>() {});
        return response.snapshot_id();
    }

    private <T> T post(String uri, String accessToken, Object body, ParameterizedTypeReference<T> type) {
        return withRateLimitRetry(() -> doPost(uri, accessToken, body, type));
    }

    private <T> T doPost(String uri, String accessToken, Object body, ParameterizedTypeReference<T> type) {
        try {
            return apiClient.post()
                .uri(uri)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .onStatus(status -> status.value() == 429, (req, res) -> {
                    throw new SpotifyRateLimitException(parseRetryAfterSeconds(res.getHeaders()));
                })
                .onStatus(status -> status.value() == 401, (req, res) -> {
                    throw new ApiException(HttpStatus.UNAUTHORIZED, "SPOTIFY_TOKEN_EXPIRED",
                        "Spotify access token expired or invalid.");
                })
                .body(type);
        } catch (SpotifyRateLimitException | ApiException e) {
            throw e;
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "SPOTIFY_UPSTREAM_ERROR",
                "Spotify request failed: " + e.getMessage());
        }
    }

    private <T> T get(String uri, String accessToken, ParameterizedTypeReference<T> type) {
        return withRateLimitRetry(() -> doGet(uri, accessToken, type));
    }

    private <T> T doGet(String uri, String accessToken, ParameterizedTypeReference<T> type) {
        try {
            return apiClient.get()
                .uri(uri)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .retrieve()
                .onStatus(status -> status.value() == 429, (req, res) -> {
                    throw new SpotifyRateLimitException(parseRetryAfterSeconds(res.getHeaders()));
                })
                .onStatus(status -> status.value() == 401, (req, res) -> {
                    throw new ApiException(HttpStatus.UNAUTHORIZED, "SPOTIFY_TOKEN_EXPIRED",
                        "Spotify access token expired or invalid.");
                })
                .onStatus(status -> status.value() == 403, (req, res) -> {
                    // Callers that expect this (getTopArtists/getTopTracks) catch
                    // FORBIDDEN specifically and degrade to an empty result; every
                    // other caller lets it propagate as a real error. Spotify's error
                    // body usually has a specific reason (e.g. restricted content) -
                    // surface it instead of a generic "Forbidden" so this is actually
                    // diagnosable instead of a guessing game.
                    String body = new String(res.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    log.warn("Spotify 403 for {} {}: {}", req.getMethod(), req.getURI(), body);
                    throw new ApiException(HttpStatus.FORBIDDEN, "SPOTIFY_UPSTREAM_ERROR",
                        "Spotify returned 403 Forbidden for this request: " + body);
                })
                .body(type);
        } catch (SpotifyRateLimitException | ApiException e) {
            throw e;
        } catch (RestClientException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "SPOTIFY_UPSTREAM_ERROR",
                "Spotify request failed: " + e.getMessage());
        }
    }

    private <T> T withRateLimitRetry(Supplier<T> call) {
        try {
            return call.get();
        } catch (SpotifyRateLimitException first) {
            if (first.getRetryAfterSeconds() > RETRY_THRESHOLD_SECONDS) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "SPOTIFY_RATE_LIMITED",
                    "Spotify temporarily limited this request.", first.getRetryAfterSeconds());
            }
            sleep(first.getRetryAfterSeconds());
            try {
                return call.get();
            } catch (SpotifyRateLimitException second) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "SPOTIFY_RATE_LIMITED",
                    "Spotify temporarily limited this request.", second.getRetryAfterSeconds());
            }
        }
    }

    private long parseRetryAfterSeconds(HttpHeaders headers) {
        String value = headers.getFirst(HttpHeaders.RETRY_AFTER);
        try {
            return value != null ? Long.parseLong(value) : 1L;
        } catch (NumberFormatException e) {
            return 1L;
        }
    }

    private void sleep(long seconds) {
        try {
            Thread.sleep(seconds * 1000L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(HttpStatus.BAD_GATEWAY, "SPOTIFY_UPSTREAM_ERROR", "Interrupted while waiting for Spotify rate limit.");
        }
    }
}
