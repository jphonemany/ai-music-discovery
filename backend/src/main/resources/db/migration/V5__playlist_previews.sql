-- Server-side state for an in-progress NL-generated playlist preview (Stage 9),
-- so a single track can be swapped (regenerate-track) without re-running the
-- whole pipeline, before the user decides whether to save it to Spotify.
-- Tracks/preferences are stored as JSONB rather than normalized child tables -
-- this is short-lived, single-user preview data (deleted once saved), not a
-- long-term record the app queries or reports on, same treatment as
-- evidence_json/preference_data_json elsewhere in this schema.
CREATE TABLE playlist_previews (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    prompt TEXT NOT NULL,
    preferences_json JSONB NOT NULL,
    tracks_json JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_playlist_previews_user ON playlist_previews (user_id);
