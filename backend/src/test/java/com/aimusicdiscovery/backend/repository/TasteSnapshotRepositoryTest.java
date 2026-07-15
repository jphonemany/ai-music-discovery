package com.aimusicdiscovery.backend.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import com.aimusicdiscovery.backend.entity.TasteSnapshot;
import com.aimusicdiscovery.backend.entity.User;

class TasteSnapshotRepositoryTest extends AbstractRepositoryTest {

    @Autowired
    private TasteSnapshotRepository repository;

    @Autowired
    private TestEntityManager entityManager;

    private User persistUser(String spotifyUserId) {
        User user = new User(spotifyUserId);
        return entityManager.persistAndFlush(user);
    }

    private TasteSnapshot persistSnapshot(User user, LocalDate date) {
        TasteSnapshot snapshot = new TasteSnapshot(user, date);
        snapshot.setPreferenceDataJson("{}");
        return entityManager.persistAndFlush(snapshot);
    }

    @Test
    void findByUserAndSnapshotDate_returnsExactDateMatch() {
        User user = persistUser("u1");
        persistSnapshot(user, LocalDate.of(2026, 7, 10));
        TasteSnapshot target = persistSnapshot(user, LocalDate.of(2026, 7, 14));

        Optional<TasteSnapshot> found = repository.findByUserAndSnapshotDate(user, LocalDate.of(2026, 7, 14));

        assertThat(found).isPresent();
        assertThat(found.get().getId()).isEqualTo(target.getId());
    }

    @Test
    void findByUserAndSnapshotDate_returnsEmptyForDateWithNoSnapshot() {
        User user = persistUser("u1");
        persistSnapshot(user, LocalDate.of(2026, 7, 14));

        assertThat(repository.findByUserAndSnapshotDate(user, LocalDate.of(2026, 7, 15))).isEmpty();
    }

    @Test
    void findByUserOrderBySnapshotDateDesc_ordersNewestFirstAndExcludesOtherUsers() {
        User user = persistUser("u1");
        User otherUser = persistUser("u2");
        persistSnapshot(user, LocalDate.of(2026, 7, 10));
        persistSnapshot(user, LocalDate.of(2026, 7, 14));
        persistSnapshot(user, LocalDate.of(2026, 7, 12));
        persistSnapshot(otherUser, LocalDate.of(2026, 7, 20));

        List<TasteSnapshot> history = repository.findByUserOrderBySnapshotDateDesc(user);

        assertThat(history).extracting(TasteSnapshot::getSnapshotDate)
            .containsExactly(LocalDate.of(2026, 7, 14), LocalDate.of(2026, 7, 12), LocalDate.of(2026, 7, 10));
    }

    @Test
    void findFirstByUserAndSnapshotDateBeforeOrderBySnapshotDateDesc_returnsClosestPriorSnapshot() {
        User user = persistUser("u1");
        persistSnapshot(user, LocalDate.of(2026, 7, 1));
        persistSnapshot(user, LocalDate.of(2026, 7, 10));
        persistSnapshot(user, LocalDate.of(2026, 7, 14));

        Optional<TasteSnapshot> baseline = repository
            .findFirstByUserAndSnapshotDateBeforeOrderBySnapshotDateDesc(user, LocalDate.of(2026, 7, 14));

        assertThat(baseline).isPresent();
        assertThat(baseline.get().getSnapshotDate()).isEqualTo(LocalDate.of(2026, 7, 10));
    }

    @Test
    void findFirstByUserAndSnapshotDateBeforeOrderBySnapshotDateDesc_returnsEmptyWhenNoEarlierSnapshotExists() {
        User user = persistUser("u1");
        persistSnapshot(user, LocalDate.of(2026, 7, 14));

        assertThat(repository.findFirstByUserAndSnapshotDateBeforeOrderBySnapshotDateDesc(user, LocalDate.of(2026, 7, 14)))
            .isEmpty();
    }

    @Test
    void secondSnapshotForSameUserAndDate_violatesUniqueConstraint() {
        User user = persistUser("u1");
        persistSnapshot(user, LocalDate.of(2026, 7, 14));

        TasteSnapshot duplicate = new TasteSnapshot(user, LocalDate.of(2026, 7, 14));
        duplicate.setPreferenceDataJson("{}");

        // IDENTITY generation means Hibernate inserts immediately on persist()
        // (not deferred to flush) to obtain the generated id, so the
        // constraint violation surfaces from persist() itself here.
        org.junit.jupiter.api.Assertions.assertThrows(
            ConstraintViolationException.class, () -> entityManager.persist(duplicate));
    }
}
