package com.aimusicdiscovery.backend.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import com.aimusicdiscovery.backend.entity.PlaylistPreview;
import com.aimusicdiscovery.backend.entity.User;

class PlaylistPreviewRepositoryTest extends AbstractRepositoryTest {

    @Autowired
    private PlaylistPreviewRepository repository;

    @Autowired
    private TestEntityManager entityManager;

    private User persistUser(String spotifyUserId) {
        return entityManager.persistAndFlush(new User(spotifyUserId));
    }

    @Test
    void findByIdAndUser_returnsPreviewOwnedByThatUser() {
        User owner = persistUser("u1");
        PlaylistPreview preview = entityManager.persistAndFlush(
            new PlaylistPreview(owner, "chill focus music", "{}", "[]"));

        Optional<PlaylistPreview> found = repository.findByIdAndUser(preview.getId(), owner);

        assertThat(found).isPresent();
    }

    @Test
    void findByIdAndUser_returnsEmptyWhenIdBelongsToAnotherUser_ownershipCheck() {
        User owner = persistUser("u1");
        User attacker = persistUser("u2");
        PlaylistPreview preview = entityManager.persistAndFlush(
            new PlaylistPreview(owner, "chill focus music", "{}", "[]"));

        // This is the exact query the regenerate-track/save-to-spotify endpoints
        // rely on to prevent one user acting on another user's preview by id.
        assertThat(repository.findByIdAndUser(preview.getId(), attacker)).isEmpty();
    }
}
