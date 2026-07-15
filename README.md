# AI Music Discovery & Playlist Analyzer

A full-stack app that analyzes a Spotify user's listening history, explains *why* it recommends what it recommends, and builds playlists from natural-language prompts. Portfolio project — see `docs/spotify-api-assessment.md` §4 for the Spotify Developer Policy considerations that shape how this is deployed.

**Status: Stage 13 (Hardening: tests, caching, query optimization, metrics) complete.** All Stage 1-12 features (login, data ingestion, Taste DNA, recommendations with explanations, NL playlist generation, playlist health analysis, recommendation feedback, taste history/comparisons) still work end to end against a real Spotify account. Stage 13 added no new user-facing features - instead: 49 new backend tests + 8 new Python tests (repository layer, previously-untested security/error-handling classes, FastAPI route wiring), application-level caching for Last.fm data/embeddings/taste profile with a measured before/after in `docs/project-metrics.md`, two real query-optimization fixes, and a rate limiter on the login endpoint. See `docs/roadmap.md` for what's next (deployment docs, diagrams, demo script).

## Planning & design documents

| Doc | Contents |
|---|---|
| [`docs/spotify-api-assessment.md`](docs/spotify-api-assessment.md) | Verified current Spotify Web API endpoint availability, deprecations, fallback data sources, required scopes, and a compliance note on Spotify's Developer Policy. **Read this first** — it drives every other doc. |
| [`docs/architecture.md`](docs/architecture.md) | System diagram, component responsibilities, key request flows (login, taste profile, recommendations, NL playlist generation, playlist analysis). |
| [`docs/requirements.md`](docs/requirements.md) | User stories, functional requirements, non-functional requirements, explicit out-of-scope list. |
| [`docs/data-model.md`](docs/data-model.md) | Entity-relationship design, adjusted from the original suggested schema based on real API constraints. |
| [`docs/api-contract.md`](docs/api-contract.md) | Draft REST API surface, error envelope, example payloads. |
| [`docs/recommendation-design.md`](docs/recommendation-design.md) | The actual math: hybrid recommendation formula, taste score formulas, playlist health score formula, clustering approach, hallucination-safe explanation generation. |
| [`docs/security-oauth.md`](docs/security-oauth.md) | How the Spotify OAuth (Authorization Code + PKCE) flow actually works: state/PKCE validation, duplicate-callback protection, token encryption, session handling, and every deliberate trade-off. |
| [`docs/roadmap.md`](docs/roadmap.md) | 14-stage build plan, what changed from the original spec, and per-stage notes on real bugs/gotchas hit along the way. |

## Technology stack

- **Frontend:** React, TypeScript, Vite, React Router, Axios
- **Backend:** Java, Spring Boot, Spring Security, Spring Data JPA, Maven
- **Database:** PostgreSQL
- **Recommendation/AI service:** Python, FastAPI, scikit-learn, Sentence-Transformers, ChromaDB, Ollama (optional, local)
- **External APIs:** Spotify Web API (OAuth 2.0 Authorization Code + PKCE), Last.fm API, MusicBrainz API

## Key limitation, up front

Spotify deprecated `recommendations`, `audio-features`, `related-artists`, and the batch `GET /v1/artists?ids=...` lookup for new API consumers (confirmed empirically in Stage 4). **As of Stage 5, verified against a real account, it goes further**: `genres` on artists and `popularity` on tracks — both individually marked deprecated — now come back **empty on every single item**, even via the still-functional `/me/top/artists`/`/me/top/tracks` endpoints. This project does not depend on any of them — the recommendation engine, similarity scoring, taste analysis, and clustering are built from Last.fm tags/similar-artists and locally computed embeddings instead, with Spotify metadata used only where it's actually still populated. This is documented in detail, not glossed over, because it's the single biggest constraint shaping the whole design.

## Directory structure

```text
ai-music-discovery/
├── frontend/                # React + TS + Vite + React Router + Axios
├── backend/                 # Spring Boot (Maven): web, security, data-jpa, postgresql, actuator, validation, flyway
├── recommendation-service/  # Python 3.11 + FastAPI + scikit-learn + sentence-transformers + chromadb
├── docker-compose.yml       # postgres, chromadb, backend, recommendation-service, frontend, optional ollama profile
├── .env.example             # Root-level documented env vars
├── README.md                # This file
└── docs/
    ├── spotify-api-assessment.md
    ├── architecture.md
    ├── requirements.md
    ├── data-model.md
    ├── api-contract.md
    ├── recommendation-design.md
    ├── security-oauth.md
    ├── roadmap.md
    └── project-metrics.md   # Added in Stage 13
```

## Local setup

**Prerequisites:** Docker Desktop, or locally: Node 20+, Java 17+/Maven, Python 3.11 (not 3.14 — some ML deps lag behind the newest CPython release; the venv below pins 3.11 deliberately).

### Option A — Docker Compose (recommended, matches production topology)

```bash
cp .env.example .env         # fill in SPOTIFY_CLIENT_ID/SECRET and TOKEN_ENCRYPTION_KEY (see Spotify setup below)
docker compose up --build
```

- Frontend: **http://127.0.0.1:5173** (not `localhost:5173` — see Spotify setup below, this isn't optional)
- Backend: http://127.0.0.1:8080 (health: http://127.0.0.1:8080/actuator/health)
- Recommendation service: http://localhost:8000 (health: http://localhost:8000/health)
- ChromaDB: http://localhost:8001
- Postgres: localhost:5432
- Ollama (optional): `docker compose --profile ollama up --build` to include it

### Spotify app setup (required for Stage 3+)

1. Create (or reuse) an app at https://developer.spotify.com/dashboard.
2. In **Settings**, add this exact Redirect URI: `http://127.0.0.1:8080/api/auth/spotify/callback` — Spotify rejects `localhost` for non-HTTPS URIs, it must be the loopback IP literal `127.0.0.1`.
3. Copy the **Client ID** and **Client Secret** into `.env` (`SPOTIFY_CLIENT_ID`, `SPOTIFY_CLIENT_SECRET`). Never commit `.env`.
4. Under **User Management**, add your own Spotify account email — required while the app is in Development Mode (≤25 users).
5. Generate a token-encryption key: `openssl rand -base64 32` → `.env`'s `TOKEN_ENCRYPTION_KEY`.
6. **Always open the app at `http://127.0.0.1:5173`, never `http://localhost:5173`.** This isn't cosmetic — `localhost` and `127.0.0.1` are different "sites" for cookie purposes, so opening the wrong one makes login appear to fail even though it actually succeeded server-side. Full explanation in `docs/security-oauth.md`.

### Option B — run each service natively

```bash
# Frontend
cd frontend && cp .env.example .env && npm install && npm run dev

# Backend (needs Postgres running locally, e.g. via `docker compose up postgres`).
# Copying .env into backend/ works because of springboot3-dotenv (see pom.xml) -
# Spring Boot has no built-in .env support otherwise. The app fails fast at
# startup if TOKEN_ENCRYPTION_KEY is missing/invalid.
cd backend && cp ../.env .env
mvn spring-boot:run

# Recommendation service
cd recommendation-service
py -3.11 -m venv .venv
.venv/Scripts/activate       # source .venv/bin/activate on macOS/Linux
pip install -r requirements.txt
cp .env.example .env
uvicorn app.main:app --reload
```

### Verifying it's wired up

Open **http://127.0.0.1:5173** (not `localhost:5173`) — the Dashboard page calls the backend's `/actuator/health` on load and shows a green/red status dot (Stage 2), and an Account section showing "Not signed in" with a **Log in with Spotify** button (Stage 3). Click it — you should land on Spotify's real login page. After logging in with your own Spotify account, you're redirected back to the Dashboard signed in, with a **Log out** button, a **View your library** link, and a **View your Taste DNA** link. `/library` (Stage 4) shows your real top artists/tracks (per time range), recently played, and playlists (click one to see its tracks). `/taste` (Stage 5) shows your computed diversity/exploration/familiarity/discovery scores and a listening-style label — with an honest "no data available" explanation instead of a fabricated number wherever Spotify doesn't actually return the underlying data (see the Key limitation note above).

**Note on sessions:** sessions are in-memory (a deliberate Stage 3 trade-off for a single-instance dev deployment, see `docs/security-oauth.md`), so restarting the backend logs you out — you'll need to log in again after any restart.

## Privacy (expanded in later stages)

This app requests only the Spotify scopes it uses (listed in `docs/spotify-api-assessment.md` §5), stores tokens encrypted at rest, and is intended for personal/portfolio use in Spotify Development Mode — not public distribution. A full data-collection/retention/deletion policy and delete-account workflow ship in Stage 3/14.

## License

TBD — will be finalized in Stage 14 alongside the rest of the public-facing README polish.
