package com.aimusicdiscovery.backend.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.aimusicdiscovery.backend.entity.PlaylistPreview;
import com.aimusicdiscovery.backend.entity.User;

public interface PlaylistPreviewRepository extends JpaRepository<PlaylistPreview, Long> {
    Optional<PlaylistPreview> findByIdAndUser(Long id, User user);
}
