package com.aimusicdiscovery.backend.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.aimusicdiscovery.backend.entity.SpotifyToken;
import com.aimusicdiscovery.backend.entity.User;

public interface SpotifyTokenRepository extends JpaRepository<SpotifyToken, Long> {
    Optional<SpotifyToken> findByUser(User user);
}
