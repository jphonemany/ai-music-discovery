package com.aimusicdiscovery.backend.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.aimusicdiscovery.backend.entity.Track;

public interface TrackRepository extends JpaRepository<Track, Long> {
    Optional<Track> findBySpotifyTrackId(String spotifyTrackId);
}
