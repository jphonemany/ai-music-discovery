package com.aimusicdiscovery.backend.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import com.aimusicdiscovery.backend.entity.Playlist;
import com.aimusicdiscovery.backend.entity.PlaylistAnalysis;
import com.aimusicdiscovery.backend.entity.User;

class PlaylistAnalysisRepositoryTest extends AbstractRepositoryTest {

    @Autowired
    private PlaylistAnalysisRepository repository;

    @Autowired
    private TestEntityManager entityManager;

    @Test
    void findByPlaylistAndSpotifySnapshotId_returnsCachedAnalysisForUnchangedSnapshot() {
        User user = entityManager.persistAndFlush(new User("u1"));
        Playlist playlist = entityManager.persistAndFlush(new Playlist(user, "sp1", "Focus"));
        entityManager.persistAndFlush(new PlaylistAnalysis(playlist, "snap-1", 72.0, "{}"));

        Optional<PlaylistAnalysis> cached = repository.findByPlaylistAndSpotifySnapshotId(playlist, "snap-1");

        assertThat(cached).isPresent();
        assertThat(cached.get().getHealthScore()).isEqualTo(72.0);
    }

    @Test
    void findByPlaylistAndSpotifySnapshotId_missesWhenPlaylistHasChanged_forcesRecompute() {
        User user = entityManager.persistAndFlush(new User("u1"));
        Playlist playlist = entityManager.persistAndFlush(new Playlist(user, "sp1", "Focus"));
        entityManager.persistAndFlush(new PlaylistAnalysis(playlist, "snap-1", 72.0, "{}"));

        // The playlist's Spotify snapshot_id changed (tracks were added/removed) -
        // this is exactly the cache-invalidation signal PlaylistAnalysisService relies on.
        assertThat(repository.findByPlaylistAndSpotifySnapshotId(playlist, "snap-2")).isEmpty();
    }
}
