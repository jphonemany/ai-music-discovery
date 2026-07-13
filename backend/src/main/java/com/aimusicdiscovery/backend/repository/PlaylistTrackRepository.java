package com.aimusicdiscovery.backend.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.aimusicdiscovery.backend.entity.Playlist;
import com.aimusicdiscovery.backend.entity.PlaylistTrack;

public interface PlaylistTrackRepository extends JpaRepository<PlaylistTrack, PlaylistTrack.PlaylistTrackId> {
    List<PlaylistTrack> findByPlaylistOrderByIdPositionAsc(Playlist playlist);
    void deleteByPlaylist(Playlist playlist);
}
