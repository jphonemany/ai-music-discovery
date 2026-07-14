package com.aimusicdiscovery.backend.spotify;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.aimusicdiscovery.backend.spotify.dto.SpotifyArtist;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyPage;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyPlaylistCreated;
import com.aimusicdiscovery.backend.spotify.dto.SpotifySimplifiedPlaylist;
import com.aimusicdiscovery.backend.spotify.dto.SpotifyTrack;
import com.aimusicdiscovery.backend.web.error.ApiException;

class SpotifyApiClientTest {

    private MockRestServiceServer mockServer;
    private SpotifyApiClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.spotify.com/v1");
        mockServer = MockRestServiceServer.bindTo(builder).build();
        client = new SpotifyApiClient(builder.build());
    }

    @Test
    void getTopArtists_retriesOnceWhenRetryAfterIsShort() {
        mockServer.expect(requestTo("https://api.spotify.com/v1/me/top/artists?time_range=medium_term&limit=50"))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "1"));
        mockServer.expect(requestTo("https://api.spotify.com/v1/me/top/artists?time_range=medium_term&limit=50"))
            .andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(
                "{\"items\":[{\"id\":\"a1\",\"name\":\"Test Artist\",\"genres\":[\"j-rock\"],\"popularity\":70}],"
                    + "\"next\":null,\"total\":1,\"limit\":50,\"offset\":0}",
                MediaType.APPLICATION_JSON));

        SpotifyPage<SpotifyArtist> result = client.getTopArtists("token", "medium_term");

        assertThat(result.items()).hasSize(1);
        assertThat(result.items().get(0).name()).isEqualTo("Test Artist");
        mockServer.verify();
    }

    @Test
    void getTopArtists_givesUpWhenRetryAfterExceedsThreshold() {
        mockServer.expect(requestTo("https://api.spotify.com/v1/me/top/artists?time_range=medium_term&limit=50"))
            .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "60"));

        assertThatThrownBy(() -> client.getTopArtists("token", "medium_term"))
            .isInstanceOf(ApiException.class)
            .satisfies(e -> {
                ApiException apiEx = (ApiException) e;
                assertThat(apiEx.getCode()).isEqualTo("SPOTIFY_RATE_LIMITED");
                assertThat(apiEx.getRetryAfterSeconds()).isEqualTo(60L);
            });
        // Only one request should have been made - no retry for a long Retry-After.
        mockServer.verify();
    }

    @Test
    void getTopArtists_returnsEmptyPageOn403InsteadOfThrowing() {
        // Spotify returns 403 (not an empty 200) when there's no listening-affinity
        // data to compute top items from - treated as "no data yet", not an error.
        mockServer.expect(requestTo("https://api.spotify.com/v1/me/top/artists?time_range=medium_term&limit=50"))
            .andRespond(withStatus(HttpStatus.FORBIDDEN)
                .body("{\"error\":{\"status\":403,\"message\":\"Forbidden\"}}")
                .contentType(MediaType.APPLICATION_JSON));

        SpotifyPage<SpotifyArtist> result = client.getTopArtists("token", "medium_term");

        assertThat(result.items()).isEmpty();
        mockServer.verify();
    }

    @Test
    void getTopArtists_mapsExpiredTokenTo401() {
        mockServer.expect(requestTo("https://api.spotify.com/v1/me/top/artists?time_range=medium_term&limit=50"))
            .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> client.getTopArtists("expired-token", "medium_term"))
            .isInstanceOf(ApiException.class)
            .satisfies(e -> assertThat(((ApiException) e).getCode()).isEqualTo("SPOTIFY_TOKEN_EXPIRED"));
    }

    @Test
    void getAllPlaylists_stillThrowsOn403_theEmptyPageDegradationIsOnlyForTopItems() {
        mockServer.expect(requestTo("https://api.spotify.com/v1/me/playlists?limit=50"))
            .andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> client.getAllPlaylists("token"))
            .isInstanceOf(ApiException.class)
            .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void getAllPlaylists_followsPaginationAcrossPages() {
        mockServer.expect(requestTo("https://api.spotify.com/v1/me/playlists?limit=50"))
            .andRespond(withSuccess(
                "{\"items\":[{\"id\":\"p1\",\"name\":\"Playlist One\"}],"
                    + "\"next\":\"https://api.spotify.com/v1/me/playlists?limit=50&offset=50\","
                    + "\"total\":2,\"limit\":50,\"offset\":0}",
                MediaType.APPLICATION_JSON));
        mockServer.expect(requestTo("https://api.spotify.com/v1/me/playlists?limit=50&offset=50"))
            .andRespond(withSuccess(
                "{\"items\":[{\"id\":\"p2\",\"name\":\"Playlist Two\"}],"
                    + "\"next\":null,\"total\":2,\"limit\":50,\"offset\":50}",
                MediaType.APPLICATION_JSON));

        var playlists = client.getAllPlaylists("token");

        assertThat(playlists).extracting(SpotifySimplifiedPlaylist::id).containsExactly("p1", "p2");
        mockServer.verify();
    }

    @Test
    void getArtistsByIds_degradesToEmptyOn403InsteadOfThrowing() {
        // GET /v1/artists (Get Several Artists) is a deprecated Spotify
        // endpoint, confirmed actively blocked (403) for this app during
        // Stage 4 development - genre backfill must degrade gracefully, not
        // fail the whole sync.
        mockServer.expect(requestTo("https://api.spotify.com/v1/artists?ids=a1,a2"))
            .andRespond(withStatus(HttpStatus.FORBIDDEN));

        var artists = client.getArtistsByIds("token", java.util.List.of("a1", "a2"));

        assertThat(artists).isEmpty();
        mockServer.verify();
    }

    @Test
    void getArtistsByIds_stillReturnsDataWhenNotBlocked() {
        mockServer.expect(requestTo("https://api.spotify.com/v1/artists?ids=a1"))
            .andRespond(withSuccess(
                "{\"artists\":[{\"id\":\"a1\",\"name\":\"Real Artist\",\"genres\":[\"j-pop\"]}]}",
                MediaType.APPLICATION_JSON));

        var artists = client.getArtistsByIds("token", java.util.List.of("a1"));

        assertThat(artists).extracting(SpotifyArtist::name).containsExactly("Real Artist");
    }

    @Test
    void searchTrackByArtist_returnsFirstMatch() {
        mockServer.expect(requestTo(startsWith("https://api.spotify.com/v1/search")))
            .andExpect(method(HttpMethod.GET))
            .andExpect(queryParam("q", "artist:%22Test%20Artist%22"))
            .andExpect(queryParam("type", "track"))
            .andExpect(queryParam("limit", "1"))
            .andRespond(withSuccess(
                "{\"tracks\":{\"items\":[{\"id\":\"t1\",\"name\":\"Best Song\","
                    + "\"artists\":[{\"id\":\"a1\",\"name\":\"Test Artist\"}]}],"
                    + "\"next\":null,\"total\":1,\"limit\":1,\"offset\":0}}",
                MediaType.APPLICATION_JSON));

        Optional<SpotifyTrack> result = client.searchTrackByArtist("token", "Test Artist");

        assertThat(result).isPresent();
        assertThat(result.get().id()).isEqualTo("t1");
        assertThat(result.get().primaryArtistName()).isEqualTo("Test Artist");
        mockServer.verify();
    }

    @Test
    void searchTrackByArtist_returnsEmptyWhenNoMatches() {
        mockServer.expect(requestTo(startsWith("https://api.spotify.com/v1/search")))
            .andRespond(withSuccess(
                "{\"tracks\":{\"items\":[],\"next\":null,\"total\":0,\"limit\":1,\"offset\":0}}",
                MediaType.APPLICATION_JSON));

        Optional<SpotifyTrack> result = client.searchTrackByArtist("token", "Nonexistent Artist");

        assertThat(result).isEmpty();
    }

    @Test
    void createPlaylist_sendsNameDescriptionAndPrivateFlag() {
        mockServer.expect(requestTo("https://api.spotify.com/v1/me/playlists"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().json("{\"name\":\"My Playlist\",\"description\":\"desc\",\"public\":false}"))
            .andRespond(withSuccess(
                "{\"id\":\"playlist123\",\"name\":\"My Playlist\",\"snapshot_id\":\"snap1\"}",
                MediaType.APPLICATION_JSON));

        SpotifyPlaylistCreated result = client.createPlaylist("token", "My Playlist", "desc");

        assertThat(result.id()).isEqualTo("playlist123");
        assertThat(result.snapshot_id()).isEqualTo("snap1");
        mockServer.verify();
    }

    @Test
    void addTracksToPlaylist_sendsUrisAndReturnsSnapshotId() {
        mockServer.expect(requestTo("https://api.spotify.com/v1/playlists/playlist123/items"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().json("{\"uris\":[\"spotify:track:t1\",\"spotify:track:t2\"]}"))
            .andRespond(withSuccess("{\"snapshot_id\":\"snap2\"}", MediaType.APPLICATION_JSON));

        String snapshotId = client.addTracksToPlaylist(
            "token", "playlist123", List.of("spotify:track:t1", "spotify:track:t2"));

        assertThat(snapshotId).isEqualTo("snap2");
        mockServer.verify();
    }
}
