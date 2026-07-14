-- Explicit recommendation feedback (Stage 11, recommendation-design.md §10).
-- Every event is kept (no uniqueness constraint) - a user can change their
-- mind or react to the same recommendation more than once, and each event
-- applies its own independent weight adjustment.
CREATE TABLE recommendation_feedback (
    id BIGSERIAL PRIMARY KEY,
    recommendation_id BIGINT NOT NULL REFERENCES recommendations(id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    feedback_type VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_recommendation_feedback_recommendation ON recommendation_feedback (recommendation_id);
CREATE INDEX idx_recommendation_feedback_user ON recommendation_feedback (user_id);
