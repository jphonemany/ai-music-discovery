package com.aimusicdiscovery.backend.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import com.aimusicdiscovery.backend.entity.RecommendationWeights;
import com.aimusicdiscovery.backend.entity.User;

class RecommendationWeightsRepositoryTest extends AbstractRepositoryTest {

    @Autowired
    private RecommendationWeightsRepository repository;

    @Autowired
    private TestEntityManager entityManager;

    private User persistUser(String spotifyUserId) {
        return entityManager.persistAndFlush(new User(spotifyUserId));
    }

    private RecommendationWeights weights(User user) {
        RecommendationWeights weights = new RecommendationWeights();
        weights.setUser(user);
        weights.setSimilarityWeight(0.35);
        weights.setTasteWeight(0.30);
        weights.setDiscoveryWeight(0.15);
        weights.setPopularityWeight(0.10);
        weights.setRepetitionWeight(0.10);
        weights.setUpdatedAt(Instant.now());
        return weights;
    }

    // V4__recommendations.sql seeds exactly one global default row
    // (user_id IS NULL) as part of the migration itself, enforced by a
    // partial unique index - so these tests build on that seeded row rather
    // than inserting a second one (which would violate uq_recommendation_weights_global).

    @Test
    void findByUserIsNull_returnsTheMigrationSeededGlobalDefaultRow() {
        User user = persistUser("u1");
        entityManager.persistAndFlush(weights(user));

        Optional<RecommendationWeights> global = repository.findByUserIsNull();

        assertThat(global).isPresent();
        assertThat(global.get().getUser()).isNull();
    }

    @Test
    void findByUser_returnsThatUsersOverrideRow_notTheGlobalDefault() {
        User user = persistUser("u1");
        RecommendationWeights userRow = entityManager.persistAndFlush(weights(user));

        Optional<RecommendationWeights> found = repository.findByUser(user);

        assertThat(found).isPresent();
        assertThat(found.get().getId()).isEqualTo(userRow.getId());
    }

    @Test
    void findByUser_returnsEmptyWhenUserHasNoOverrideRowYet() {
        User user = persistUser("u1");

        assertThat(repository.findByUser(user)).isEmpty();
    }

    @Test
    void secondGlobalDefaultRow_violatesPartialUniqueIndex() {
        org.junit.jupiter.api.Assertions.assertThrows(
            org.hibernate.exception.ConstraintViolationException.class,
            () -> entityManager.persist(weights(null)));
    }
}
