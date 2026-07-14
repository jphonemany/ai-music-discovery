package com.aimusicdiscovery.backend.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.aimusicdiscovery.backend.entity.Playlist;
import com.aimusicdiscovery.backend.entity.PlaylistAnalysis;

public interface PlaylistAnalysisRepository extends JpaRepository<PlaylistAnalysis, Long> {
    Optional<PlaylistAnalysis> findByPlaylistAndSpotifySnapshotId(Playlist playlist, String spotifySnapshotId);
}
