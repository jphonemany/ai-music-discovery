# Data Model (Entity-Relationship Design)

This adjusts the originally suggested schema in two places based on the API assessment: `listening_events` is documented as periodic-snapshot data (not full history), and a few tables are added to support tag-based signals, configurable weights, and analysis caching that the recommendation design needs. Everything else matches the original spec.

## 1. Entities

### `users`
`id (PK)`, `spotify_user_id (unique)`, `display_name`, `email (nullable)`, `image_url`, `created_at`, `updated_at`

### `spotify_tokens`
`id (PK)`, `user_id (FK -> users, unique)`, `encrypted_access_token`, `encrypted_refresh_token`, `expires_at`, `updated_at`
- 1:1 with `users`. Encryption key is an app-level secret (env var), never logged.

### `artists`
`id (PK)`, `spotify_artist_id (unique, nullable)`, `musicbrainz_id (nullable)`, `name`, `popularity (nullable, deprecated Spotify field — store if present, don't depend on it)`, `image_url`, `external_url`, `created_at`, `updated_at`

### `tracks`
`id (PK)`, `spotify_track_id (unique)`, `title`, `artist_name`, `primary_artist_id (FK -> artists, nullable)`, `album_name`, `popularity`, `duration_ms`, `explicit`, `image_url`, `external_url`, `preview_url (nullable — frequently null, never required)`, `created_at`, `updated_at`

### `genres`
`id (PK)`, `name (unique)`, `source (enum: spotify | lastfm | musicbrainz)`
- Same genre string from different sources is deduped on `name`; `source` records provenance for the first time it was seen, not exclusivity.

### `artist_genres`
`artist_id (FK)`, `genre_id (FK)`, PK on (`artist_id`,`genre_id`)

### `artist_tags` *(new — Last.fm/MusicBrainz mood/style tags, distinct from genre taxonomy)*
`artist_id (FK)`, `tag (text)`, `weight (int, source-provided relevance 0-100)`, `source (enum: lastfm | musicbrainz)`
- Feeds the embedding text and the mood/energy heuristics that replace Spotify's deprecated audio-features.

### `listening_events`
`id (PK)`, `user_id (FK)`, `track_id (FK)`, `played_at (timestamp)`, `source (enum: recently_played | top_short_term | top_medium_term | top_long_term)`, `ingested_at`
- **Documentation note:** this is a deduplicated log of what the polling job observed, not Spotify's full history. `source` disambiguates why a row exists (actually played vs. inferred from a top-tracks ranking snapshot).

### `playlists`
`id (PK)`, `user_id (FK)`, `spotify_playlist_id (unique)`, `name`, `description`, `snapshot_id`, `is_generated (bool)`, `generation_prompt (nullable text)`, `created_at`, `updated_at`
- `is_generated`/`generation_prompt` added to distinguish app-created playlists (for the "saved generated playlists" dashboard section) from imported ones, without a separate table.

### `playlist_tracks`
`playlist_id (FK)`, `track_id (FK)`, `position (int)`, PK on (`playlist_id`,`position`)

### `recommendations`
`id (PK)`, `user_id (FK)`, `track_id (FK)`, `recommendation_score`, `similarity_score`, `novelty_score`, `diversity_score`, `popularity_score`, `repetition_penalty`, `confidence_score`, `evidence_json (jsonb — matched artists/genres/tags used to build the explanation)`, `explanation (text)`, `context (enum: general | prompt_generated | playlist_fill)`, `generated_at`

### `recommendation_feedback`
`id (PK)`, `recommendation_id (FK)`, `user_id (FK)`, `feedback_type (enum: like | dislike | already_know | too_similar | too_unfamiliar | more_like_this | less_of_genre)`, `created_at`

### `recommendation_weights` *(new — makes FR-5's formula configurable without redeploys)*
`id (PK)`, `user_id (FK, nullable — null row = global default)`, `similarity_weight`, `taste_weight`, `discovery_weight`, `popularity_weight`, `repetition_weight`, `updated_at`
- Backend loads the user-specific row if present, else the global default row. Adjusted by the feedback-driven personalization loop (Stage 11).

### `playlist_analysis` *(new — the caching layer the spec's "cache playlist analysis results by snapshot ID" requires a place to live)*
`id (PK)`, `playlist_id (FK)`, `spotify_snapshot_id`, `health_score`, `analysis_json (jsonb — full breakdown: diversity, repetition, popularity distribution, duplicates, suggestions)`, `analyzed_at`
- Unique on (`playlist_id`,`spotify_snapshot_id`); a re-analysis request for an unchanged snapshot serves this row instead of recomputing.

### `taste_snapshots`
`id (PK)`, `user_id (FK)`, `snapshot_date`, `genre_diversity_score`, `artist_diversity_score`, `discovery_score`, `familiarity_score`, `preference_data_json (jsonb)`, `created_at`

## 2. Relationships summary

- `users` 1—1 `spotify_tokens`
- `users` 1—N `listening_events`, `playlists`, `recommendations`, `taste_snapshots`, `recommendation_feedback`, `recommendation_weights` (0-or-1 per user)
- `artists` N—M `genres` via `artist_genres`; `artists` 1—N `artist_tags`
- `tracks` N—1 `artists` (`primary_artist_id`)
- `playlists` N—M `tracks` via `playlist_tracks`; `playlists` 1—N `playlist_analysis`
- `recommendations` N—1 `tracks`, N—1 `users`; `recommendations` 1—N `recommendation_feedback`

## 3. Normalization notes

- Structured/queryable facts (scores, foreign keys, timestamps) are normalized columns so they can be indexed and aggregated in SQL.
- `evidence_json`, `analysis_json`, `preference_data_json` are JSONB because their shape is inherently variable-length (a variable number of matched artists/tags per recommendation, a variable number of suggestions per analysis) and they are always read as a whole alongside their parent row, never queried by internal field in v1 — a good fit for JSONB per the spec's own guidance.
- Vector embeddings are **not** stored in Postgres; they live in ChromaDB, keyed by `artist_id`/`track_id` string ids, so Postgres remains the relational source of truth and Chroma stays purely a semantic-search index that can be rebuilt from Postgres data at any time.

## 4. Indexes worth calling out now (implemented in Stage 2/4 migrations)

- `listening_events(user_id, played_at desc)` — recency queries.
- `recommendations(user_id, generated_at desc)` — feed queries.
- `playlist_analysis(playlist_id, spotify_snapshot_id)` unique — cache lookup.
- `taste_snapshots(user_id, snapshot_date desc)` — trend/comparison queries.
