-- Stage 13: playlists.user_id had no supporting index for
-- PlaylistRepository.findByUserOrderByNameAsc, unlike every sibling
-- user-scoped table (listening_events, taste_snapshots, recommendations, etc).
CREATE INDEX idx_playlists_user_id ON playlists (user_id);
