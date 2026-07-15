package com.aimusicdiscovery.backend.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import com.aimusicdiscovery.backend.entity.Recommendation;
import com.aimusicdiscovery.backend.entity.Track;
import com.aimusicdiscovery.backend.entity.User;

class RecommendationRepositoryTest extends AbstractRepositoryTest {

    @Autowired
    private RecommendationRepository repository;

    @Autowired
    private TestEntityManager entityManager;

    private Recommendation recommendation(User user, Track track, Instant generatedAt) {
        Recommendation rec = new Recommendation(user, track, Recommendation.Context.GENERAL);
        rec.setRecommendationScore(0.8);
        rec.setSimilarityScore(0.7);
        rec.setNoveltyScore(0.6);
        rec.setPopularityScore(0.5);
        rec.setRepetitionPenalty(0.0);
        rec.setConfidenceScore(0.9);
        rec.setEvidenceJson("{}");
        rec.setGeneratedAt(generatedAt);
        return rec;
    }

    @Test
    void findByUserOrderByGeneratedAtDesc_ordersNewestFirstAndScopesToUser() {
        User user = entityManager.persistAndFlush(new User("u1"));
        User otherUser = entityManager.persistAndFlush(new User("u2"));
        Track trackA = entityManager.persistAndFlush(new Track("ta", "Track A", "Artist"));
        Track trackB = entityManager.persistAndFlush(new Track("tb", "Track B", "Artist"));
        Track trackC = entityManager.persistAndFlush(new Track("tc", "Track C", "Artist"));

        entityManager.persistAndFlush(recommendation(user, trackA, Instant.parse("2026-07-10T00:00:00Z")));
        entityManager.persistAndFlush(recommendation(user, trackB, Instant.parse("2026-07-14T00:00:00Z")));
        entityManager.persistAndFlush(recommendation(otherUser, trackC, Instant.parse("2026-07-20T00:00:00Z")));

        List<Recommendation> feed = repository.findByUserOrderByGeneratedAtDesc(user);

        assertThat(feed).extracting(r -> r.getTrack().getSpotifyTrackId())
            .containsExactly("tb", "ta");
    }
}
