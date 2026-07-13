package com.aimusicdiscovery.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.aimusicdiscovery.backend.entity.Playlist;
import com.aimusicdiscovery.backend.entity.User;

public interface PlaylistRepository extends JpaRepository<Playlist, Long> {
    Optional<Playlist> findBySpotifyPlaylistId(String spotifyPlaylistId);
    List<Playlist> findByUserOrderByNameAsc(User user);
}
