CREATE TABLE taste_snapshots (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    snapshot_date DATE NOT NULL,
    genre_diversity_score INTEGER,
    artist_diversity_score INTEGER,
    discovery_score INTEGER,
    familiarity_score INTEGER,
    preference_data_json JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_taste_snapshots_user_date ON taste_snapshots (user_id, snapshot_date DESC);

-- At most one snapshot per user per day - both the automatic capture (GET
-- /api/taste/profile) and the explicit one (POST /api/taste/snapshots) upsert
-- into today's row rather than creating duplicates. See recommendation-design.md §7.
CREATE UNIQUE INDEX uq_taste_snapshots_user_date ON taste_snapshots (user_id, snapshot_date);
