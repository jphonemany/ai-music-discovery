CREATE TABLE genres (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(255) NOT NULL UNIQUE,
    source VARCHAR(32) NOT NULL
);

CREATE TABLE artists (
    id BIGSERIAL PRIMARY KEY,
    spotify_artist_id VARCHAR(64) UNIQUE,
    musicbrainz_id VARCHAR(64),
    name VARCHAR(255) NOT NULL,
    popularity INTEGER,
    image_url TEXT,
    external_url TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE artist_genres (
    artist_id BIGINT NOT NULL REFERENCES artists(id) ON DELETE CASCADE,
    genre_id BIGINT NOT NULL REFERENCES genres(id) ON DELETE CASCADE,
    PRIMARY KEY (artist_id, genre_id)
);

CREATE TABLE tracks (
    id BIGSERIAL PRIMARY KEY,
    spotify_track_id VARCHAR(64) NOT NULL UNIQUE,
    title VARCHAR(500) NOT NULL,
    artist_name VARCHAR(500) NOT NULL,
    primary_artist_id BIGINT REFERENCES artists(id),
    album_name VARCHAR(500),
    popularity INTEGER,
    duration_ms INTEGER,
    explicit BOOLEAN NOT NULL DEFAULT false,
    image_url TEXT,
    external_url TEXT,
    preview_url TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE listening_events (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    track_id BIGINT NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    played_at TIMESTAMPTZ NOT NULL,
    source VARCHAR(32) NOT NULL,
    ingested_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_listening_events_user_played_at ON listening_events (user_id, played_at DESC);
CREATE INDEX idx_listening_events_user_track_source ON listening_events (user_id, track_id, source);

CREATE TABLE playlists (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    spotify_playlist_id VARCHAR(64) NOT NULL UNIQUE,
    name VARCHAR(500) NOT NULL,
    description TEXT,
    snapshot_id VARCHAR(255),
    is_generated BOOLEAN NOT NULL DEFAULT false,
    generation_prompt TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE playlist_tracks (
    playlist_id BIGINT NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
    track_id BIGINT NOT NULL REFERENCES tracks(id) ON DELETE CASCADE,
    position INTEGER NOT NULL,
    PRIMARY KEY (playlist_id, position)
);
