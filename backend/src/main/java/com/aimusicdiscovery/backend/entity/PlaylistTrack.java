package com.aimusicdiscovery.backend.entity;

import java.io.Serializable;
import java.util.Objects;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "playlist_tracks")
@Getter
@Setter
@NoArgsConstructor
public class PlaylistTrack {

    @EmbeddedId
    private PlaylistTrackId id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId("playlistId")
    @JoinColumn(name = "playlist_id")
    private Playlist playlist;

    // EAGER (SQL JOIN, no @BatchSize needed): PlaylistController/PlaylistAnalysisService
    // read pt.getTrack() outside the syncing transaction (open-in-view is off),
    // and a LAZY proxy here throws LazyInitializationException at that point -
    // found live, same bug class already fixed for Artist.genres/Recommendation.track.
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "track_id")
    private Track track;

    public PlaylistTrack(Playlist playlist, Track track, int position) {
        this.playlist = playlist;
        this.track = track;
        this.id = new PlaylistTrackId(playlist.getId(), position);
    }

    @Embeddable
    @Getter
    @Setter
    @NoArgsConstructor
    public static class PlaylistTrackId implements Serializable {
        @Column(name = "playlist_id")
        private Long playlistId;

        @Column(name = "position")
        private Integer position;

        public PlaylistTrackId(Long playlistId, Integer position) {
            this.playlistId = playlistId;
            this.position = position;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PlaylistTrackId that)) return false;
            return Objects.equals(playlistId, that.playlistId) && Objects.equals(position, that.position);
        }

        @Override
        public int hashCode() {
            return Objects.hash(playlistId, position);
        }
    }
}
