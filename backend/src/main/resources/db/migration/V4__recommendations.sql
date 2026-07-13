CREATE TABLE recommendation_weights (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT REFERENCES users(id) ON DELETE CASCADE,
    similarity_weight DOUBLE PRECISION NOT NULL,
    taste_weight DOUBLE PRECISION NOT NULL,
    discovery_weight DOUBLE PRECISION NOT NULL,
    popularity_weight DOUBLE PRECISION NOT NULL,
    repetition_weight DOUBLE PRECISION NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Global default row (user_id IS NULL). Per-user override rows are added by
-- the Stage 11 feedback loop; a partial unique index enforces at most one
-- global default and at most one row per user.
CREATE UNIQUE INDEX uq_recommendation_weights_global ON recommendation_weights ((1)) WHERE user_id IS NULL;
CREATE UNIQUE INDEX uq_recommendation_weights_user ON recommendation_weights (user_id) WHERE user_id IS NOT NULL;

-- Defaults documented in docs/recommendation-design.md §3.
INSERT INTO recommendation_weights (user_id, similarity_weight, taste_weight, discovery_weight, popularity_weight, repetition_weight)
VALUES (NULL, 0.35, 0.30, 0.15, 0.10, 0.10);

CREATE TABLE recommendations (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    track_id BIGINT NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    recommendation_score DOUBLE PRECISION NOT NULL,
    similarity_score DOUBLE PRECISION NOT NULL,
    novelty_score DOUBLE PRECISION NOT NULL,
    diversity_score DOUBLE PRECISION,
    popularity_score DOUBLE PRECISION NOT NULL,
    repetition_penalty DOUBLE PRECISION NOT NULL,
    confidence_score DOUBLE PRECISION NOT NULL,
    evidence_json JSONB NOT NULL,
    explanation TEXT,
    context VARCHAR(32) NOT NULL,
    generated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_recommendations_user_generated_at ON recommendations (user_id, generated_at DESC);
