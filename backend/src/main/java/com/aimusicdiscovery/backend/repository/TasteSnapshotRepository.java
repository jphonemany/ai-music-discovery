package com.aimusicdiscovery.backend.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.aimusicdiscovery.backend.entity.TasteSnapshot;
import com.aimusicdiscovery.backend.entity.User;

public interface TasteSnapshotRepository extends JpaRepository<TasteSnapshot, Long> {
    Optional<TasteSnapshot> findByUserAndSnapshotDate(User user, LocalDate snapshotDate);

    List<TasteSnapshot> findByUserOrderBySnapshotDateDesc(User user);

    /** Most recent snapshot strictly before the given date - the baseline for discovery-rate comparison. */
    Optional<TasteSnapshot> findFirstByUserAndSnapshotDateBeforeOrderBySnapshotDateDesc(User user, LocalDate date);
}
