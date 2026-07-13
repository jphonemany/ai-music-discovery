package com.aimusicdiscovery.backend.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.aimusicdiscovery.backend.entity.Recommendation;
import com.aimusicdiscovery.backend.entity.User;

public interface RecommendationRepository extends JpaRepository<Recommendation, Long> {
    List<Recommendation> findByUserOrderByGeneratedAtDesc(User user);
}
