package com.aimusicdiscovery.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.aimusicdiscovery.backend.entity.Artist;

public interface ArtistRepository extends JpaRepository<Artist, Long> {
    Optional<Artist> findBySpotifyArtistId(String spotifyArtistId);
    List<Artist> findBySpotifyArtistIdIn(List<String> spotifyArtistIds);
}
