# Architecture Overview

**As-built, not as-originally-planned.** This doc is kept in sync with the actual code (last corrected in Stage 14) - see `docs/roadmap.md` for the handful of places the real implementation diverged from the Stage 1 plan (most notably: no ChromaDB, no JWT - both mentioned in earlier drafts of this doc but never actually built that way).

## 1. System diagram

A rendered version of this diagram is at [`architecture-diagram.svg`](architecture-diagram.svg).

```
                        ┌─────────────────────┐
                        │   Spotify Web API    │
                        │ (OAuth, profile,     │
                        │  top items, playlists)│
                        └──────────▲───────────┘
                                   │ HTTPS (server-to-server)
                                   │
┌───────────────┐   REST/JSON   ┌──┴──────────────────┐   REST/JSON   ┌────────────────────────┐
│  React + TS    │◄─────────────►│   Spring Boot         │◄─────────────►│  FastAPI recommendation  │
│  Frontend      │  (HttpOnly    │   Backend             │  (internal,   │  service                 │
│  (Vite)        │  session      │                        │  service-to-  │                          │
└───────────────┘  cookie)       │  - OAuth + PKCE        │  service)     │  - Last.fm similarity    │
                                  │  - Token storage/      │               │  - Hybrid ranking        │
                                  │    encryption           │               │  - Sentence-transformer  │
                                  │  - Spotify client       │               │    embeddings (in-       │
                                  │  - Domain persistence   │               │    process cosine sim,   │
                                  │  - REST API for FE      │               │    no vector DB)         │
                                  │  - Playlist create/save │               │  - Prompt parsing        │
                                  │  - In-process caching   │               │  - Explanation payloads  │
                                  │    (Caffeine)           │               │  - In-process caching    │
                                  └───────────┬────────────┘               │    (lru_cache, TTL dict) │
                                              │ JDBC                       └────────────┬─────────────┘
                                  ┌───────────▼────────────┐                            │
                                  │      PostgreSQL          │               ┌────────────▼─────────────┐
                                  │  (users, tokens*, tracks,│               │  Last.fm API / MusicBrainz │
                                  │   artists, playlists,    │               │  (external, HTTP)          │
                                  │   recommendations,       │               └────────────────────────────┘
                                  │   feedback, snapshots)   │               ┌────────────────────────────┐
                                  └───────────────────────────┘               │  Ollama (local, optional)   │
                                                                               │  NL explanations + prompt   │
                                                                               │  parsing assist              │
                                                                               └────────────────────────────┘
```
`*` tokens are encrypted at rest (Stage 3). No ChromaDB: candidate pools per request are small enough that plain numpy cosine similarity is sufficient - an ANN vector index was planned in Stage 1 but never needed, and the unused dependency/Docker service were removed in Stage 14 rather than left as dead weight.

## 2. Why this split

- **Spring Boot backend** is the system of record and the only component that talks to Spotify with user credentials. It owns auth, persistence, and anything security/compliance-sensitive. This matches its stated responsibilities and keeps the Python service stateless with respect to secrets — it never sees a Spotify token.
- **FastAPI recommendation service** is a stateless (per-request) compute service: given track/artist/user-feature payloads from the backend, it returns scores, clusters, embeddings-based candidates, and explanation evidence. It does not call Spotify directly and does not persist anything long-lived on its own — Postgres remains the single source of truth, owned by the backend. This keeps the ML surface swappable/testable in isolation (pytest can drive it with fixture data, no Spotify or DB dependency).
- **React frontend** never receives a raw Spotify access token. It authenticates against the Spring Boot backend's own session (HTTP-only cookie or backend-issued JWT), and the backend proxies/aggregates Spotify + recommendation-service calls. This satisfies "no secrets in frontend" and "no tokens sent unnecessarily to the frontend."

## 3. Key request flows

### 3.1 Login
1. Frontend hits `GET /api/auth/spotify/login` on the backend.
2. Backend generates PKCE `code_verifier`/`code_challenge` + a random `state`, stores both server-side (short-lived, e.g. a signed cookie or server cache keyed by state), redirects browser to Spotify's `/authorize`.
3. Spotify redirects back to `GET /api/auth/spotify/callback?code=...&state=...`.
4. Backend validates `state` (reject/replay-protect duplicate callbacks — see Security doc in Stage 3), exchanges `code` + `code_verifier` for tokens server-side, encrypts and persists tokens, creates/updates the `users` row, issues its own session to the frontend.
5. Frontend calls `GET /api/auth/status` to confirm session, then loads the dashboard.

### 3.2 Taste profile generation
1. Frontend requests `GET /api/taste/profile`.
2. Backend checks for a fresh cached snapshot; if stale, pulls top artists/tracks (3 time ranges), recently played, and saved tracks from Spotify (paginated, rate-limit-aware), upserts `artists`/`tracks`/`genres`/`artist_genres`/`listening_events`.
3. Backend calls the recommendation service's feature-engineering endpoint (or computes deterministic scores itself — see Stage 5 decision) to get diversity/discovery/familiarity metrics.
4. Backend persists a `taste_snapshots` row, returns the profile DTO to the frontend for chart rendering.

### 3.3 Recommendation generation
1. Frontend calls `POST /api/recommendations/generate` (optionally scoped by mood/context).
2. Backend assembles the user's current feature set (top artists/genres, saved tracks, prior feedback) and candidate pool (from Last.fm similar-artists expansion + the user's own library adjacency), sends it to the FastAPI service's `/rank` endpoint.
3. FastAPI computes hybrid scores + evidence per candidate, returns ranked list with score breakdown and explanation evidence (structured, not prose yet).
4. Backend optionally calls Ollama (via the Python service or directly) to turn evidence into prose; if unavailable, falls back to a template renderer. Backend persists `recommendations` rows, returns DTOs to frontend.

### 3.4 Natural-language playlist generation
1. Frontend sends the raw prompt to `POST /api/playlists/generate`.
2. Backend forwards the prompt (plus the user's taste context) to the FastAPI service's `/prompt/parse` endpoint, which returns structured preferences (mood/energy/genres/vocal preference/novelty/familiarity) using Ollama when available, otherwise a lexicon+embedding classifier.
3. Backend/FastAPI run the same ranking pipeline as 3.3, constrained by the structured preferences, and return a candidate playlist for preview (not yet saved to Spotify).
4. User adjusts (remove/regenerate/sliders), then `POST /api/playlists/save-to-spotify` creates the playlist via the Spotify API and persists it locally.

### 3.5 Playlist analyzer
1. Frontend calls `POST /api/playlists/{id}/analyze`.
2. Backend fetches playlist tracks (paginated) if not already cached against the playlist's current `snapshot_id`; if the Spotify snapshot_id is unchanged since last analysis, serves the cached analysis (this is the caching strategy referenced in the metrics/caching requirements).
3. Backend computes/collects the health score components (own logic or delegated to FastAPI for the similarity-heavy parts — duplicate/near-duplicate detection via embeddings), returns the health report.

## 4. Deployment

### 4.1 Local/dev (what this project actually runs on)

`docker-compose.yml` runs: `postgres`, `backend` (Spring Boot), `recommendation-service` (FastAPI), `frontend` (Vite dev server), and optionally `ollama` (`--profile ollama`). Each service reads config from its own `.env`; root `.env.example` documents the full set. Two supported paths: full `docker compose up --build`, or running each service natively (see README's Option B) - this project's own development happened almost entirely via the native path, since it makes live debugging against real Spotify data faster to iterate on.

### 4.2 Why this project is not deployed to a public URL

Spotify's Web API enforces a hard cap of 25 authorized users for apps in **Development Mode** (see `docs/spotify-api-assessment.md` §4) - anyone who isn't manually added to the app's user list in the Spotify Developer Dashboard cannot log in at all, regardless of where the app is hosted. Requesting **Extended Quota Mode** (the tier that removes this cap) requires Spotify's manual review and, per their current policy, is oriented around commercial/production use cases with defined data-handling commitments this project doesn't make (see the compliance note in `spotify-api-assessment.md`). For a personal portfolio project, staying in Development Mode and adding reviewers/interviewers by email is the correct choice, not a limitation to work around - deploying this publicly wouldn't actually let strangers use it anyway.

### 4.3 What a real deployment would look like, if it were needed

Documented here as the honest answer to "how would you deploy this," not as something built out:

- **Frontend**: static build (`npm run build`) served from any static host/CDN (Vercel, Netlify, S3+CloudFront) - it's a plain Vite/React SPA with no server-side rendering requirement.
- **Backend**: the Spring Boot jar behind any container host (Fly.io, Railway, a small VM) with a managed Postgres instance. Two things would need to change from the local setup: `SESSION_COOKIE_SECURE=true` (already a documented flag, just defaulted off for local HTTP), and `OAuthStateStore`/`HttpSession` would need a shared backing store (Redis) the moment there's more than one backend instance - both are explicitly documented as single-instance-only trade-offs in `docs/security-oauth.md`, not oversights.
- **Recommendation-service**: same container-host treatment; note the sentence-transformers model download/warm-up cost (Stage 13's `project-metrics.md`) means the deploy process should wait for a successful `/health` check before routing traffic, not just wait for the process to start.
- **Ollama**: realistically dropped in a real deployment rather than self-hosted - it's already designed to degrade gracefully to the template-based explanation fallback (`ExplanationValidator`) when unavailable, so this isn't a functionality loss, just a cost/ops trade-off already built into the design.
- **Secrets**: `TOKEN_ENCRYPTION_KEY`, `SPOTIFY_CLIENT_SECRET`, and the Last.fm API key would move from `.env` files to the host's actual secret manager - nothing in the code assumes `.env` specifically, `springboot3-dotenv`/`pydantic-settings` both just read from `os.environ` first if present.

## 5. Non-goals for this project

- No audio playback (no `streaming` scope, no Web Playback SDK).
- No multi-tenant/public SaaS distribution (see compliance note in the API assessment doc) — this is a single-user-at-a-time portfolio deployment model, Development Mode Spotify app.
- No training of any ML model on Spotify content itself (per policy); all ML (embeddings, clustering, ranking) operates on metadata Spotify explicitly returns for personalization use plus external sources (Last.fm/MusicBrainz) and the user's own feedback data.
