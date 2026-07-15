package com.aimusicdiscovery.backend.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import com.aimusicdiscovery.backend.entity.Playlist;
import com.aimusicdiscovery.backend.entity.User;

class PlaylistRepositoryTest extends AbstractRepositoryTest {

    @Autowired
    private PlaylistRepository repository;

    @Autowired
    private TestEntityManager entityManager;

    private User persistUser(String spotifyUserId) {
        return entityManager.persistAndFlush(new User(spotifyUserId));
    }

    @Test
    void findBySpotifyPlaylistId_returnsMatch() {
        User user = persistUser("u1");
        entityManager.persistAndFlush(new Playlist(user, "spotify123", "Road Trip"));

        Optional<Playlist> found = repository.findBySpotifyPlaylistId("spotify123");

        assertThat(found).isPresent();
        assertThat(found.get().getName()).isEqualTo("Road Trip");
    }

    @Test
    void findBySpotifyPlaylistId_returnsEmptyForUnknownId() {
        assertThat(repository.findBySpotifyPlaylistId("nonexistent")).isEmpty();
    }

    @Test
    void findByUserOrderByNameAsc_ordersAlphabeticallyAndScopesToOwner() {
        User user = persistUser("u1");
        User otherUser = persistUser("u2");
        entityManager.persistAndFlush(new Playlist(user, "sp-b", "Beach Vibes"));
        entityManager.persistAndFlush(new Playlist(user, "sp-a", "Acoustic Mornings"));
        entityManager.persistAndFlush(new Playlist(otherUser, "sp-z", "Zen Focus"));

        List<Playlist> playlists = repository.findByUserOrderByNameAsc(user);

        assertThat(playlists).extracting(Playlist::getName)
            .containsExactly("Acoustic Mornings", "Beach Vibes");
    }
}
