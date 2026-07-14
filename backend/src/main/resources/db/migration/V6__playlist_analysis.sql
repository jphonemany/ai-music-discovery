-- Playlist health analysis cache (Stage 10, recommendation-design.md §8).
-- A re-analysis request for an unchanged Spotify snapshot serves this row
-- instead of recomputing (architecture.md §3.5) - Last.fm tag lookups and
-- embedding-based near-duplicate detection aren't cheap enough to redo on
-- every page view of a playlist that hasn't changed.
CREATE TABLE playlist_analysis (
    id BIGSERIAL PRIMARY KEY,
    playlist_id BIGINT NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
    spotify_snapshot_id VARCHAR(255) NOT NULL,
    health_score DOUBLE PRECISION NOT NULL,
    analysis_json JSONB NOT NULL,
    analyzed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX uq_playlist_analysis_snapshot ON playlist_analysis (playlist_id, spotify_snapshot_id);
