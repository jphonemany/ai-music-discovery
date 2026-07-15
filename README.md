# AI Music Discovery & Playlist Analyzer

A full-stack app that analyzes a Spotify user's listening history, explains *why* it recommends what it recommends, and builds playlists from natural-language prompts. Portfolio project — see `docs/spotify-api-assessment.md` §4 for the Spotify Developer Policy considerations that shape how this is deployed.

**Status: All 14 planned stages complete.** Login, data ingestion, Taste DNA, a Last.fm-powered recommendation feed with hallucination-checked explanations, recommendation feedback that personalizes each user's own weights, natural-language playlist generation, saving playlists to Spotify, a playlist health analyzer, taste history/comparisons, and a full account-deletion workflow all work end to end against a real Spotify account - 209 backend tests + 88 Python tests pass. See [`docs/roadmap.md`](docs/roadmap.md) for the full 14-stage build log (including every real bug found along the way), [`docs/project-metrics.md`](docs/project-metrics.md) for real measured performance/caching numbers, and [`docs/demo-script.md`](docs/demo-script.md) for a guided walkthrough.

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
| [`docs/project-metrics.md`](docs/project-metrics.md) | Real, Actuator-measured latency and caching numbers - not benchmark estimates. |
| [`docs/demo-script.md`](docs/demo-script.md) | A guided walkthrough for presenting the project live. |
| [`docs/resume-bullets.md`](docs/resume-bullets.md) | Draft resume/portfolio bullets summarizing the project. |

## Technology stack

- **Frontend:** React, TypeScript, Vite, React Router, Axios
- **Backend:** Java, Spring Boot, Spring Security, Spring Data JPA, Maven
- **Database:** PostgreSQL
- **Recommendation/AI service:** Python, FastAPI, Sentence-Transformers, Ollama (optional, local)
- **External APIs:** Spotify Web API (OAuth 2.0 Authorization Code + PKCE), Last.fm API, MusicBrainz API

## Key limitation, up front

Spotify deprecated `recommendations`, `audio-features`, `related-artists`, and the batch `GET /v1/artists?ids=...` lookup for new API consumers (confirmed empirically in Stage 4). **As of Stage 5, verified against a real account, it goes further**: `genres` on artists and `popularity` on tracks — both individually marked deprecated — now come back **empty on every single item**, even via the still-functional `/me/top/artists`/`/me/top/tracks` endpoints. This project does not depend on any of them — the recommendation engine, similarity scoring, taste analysis, and clustering are built from Last.fm tags/similar-artists and locally computed embeddings instead, with Spotify metadata used only where it's actually still populated. This is documented in detail, not glossed over, because it's the single biggest constraint shaping the whole design.

## Directory structure

```text
ai-music-discovery/
├── frontend/                # React + TS + Vite + React Router + Axios
├── backend/                 # Spring Boot (Maven): web, security, data-jpa, postgresql, actuator, validation, flyway
├── recommendation-service/  # Python 3.11 + FastAPI + sentence-transformers
├── docker-compose.yml       # postgres, backend, recommendation-service, frontend, optional ollama profile
├── .env.example             # Root-level documented env vars
├── README.md                # This file
└── docs/
    ├── spotify-api-assessment.md
    ├── architecture.md
    ├── architecture-diagram.svg  # Added in Stage 14
    ├── requirements.md
    ├── data-model.md
    ├── api-contract.md
    ├── recommendation-design.md
    ├── security-oauth.md
    ├── roadmap.md
    ├── project-metrics.md   # Added in Stage 13
    ├── demo-script.md       # Added in Stage 14
    └── resume-bullets.md    # Added in Stage 14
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

Open **http://127.0.0.1:5173** (not `localhost:5173`) — the Dashboard shows a green/red backend-health dot and an Account section with a **Log in with Spotify** button. Click it, log in with your own account, and you land back on the Dashboard signed in. From there:

- `/library` — real top artists/tracks (per time range), recently played, and playlists; click a playlist to see its tracks and run a health analysis (duplicate detection, genre consistency, discovery balance).
- `/taste` — computed diversity/exploration/familiarity/discovery scores with an honest "no data available" note instead of a fabricated number wherever Spotify doesn't return the underlying data (see the Key limitation note above), plus a taste-history table and a snapshot comparison tool.
- `/recommendations` — a Last.fm-powered recommendation feed with plain-language explanations; feedback buttons (like/dislike/too similar/etc.) personalize your own recommendation weights over time.
- `/generate` — build a playlist from a natural-language prompt, regenerate individual tracks, and save the result to your real Spotify account.
- Dashboard's **Delete account** section — permanently deletes this app's local copy of your data (not your real Spotify account/library) and links to Spotify's own app-access settings to revoke the OAuth grant separately.

**Note on sessions:** sessions are in-memory (a deliberate Stage 3 trade-off for a single-instance dev deployment, see `docs/security-oauth.md`), so restarting the backend logs you out — you'll need to log in again after any restart.

## Privacy

This app requests only the Spotify scopes it uses (listed in `docs/spotify-api-assessment.md` §5), stores tokens encrypted at rest (AES-256-GCM), and is intended for personal/portfolio use in Spotify Development Mode — not public distribution. `DELETE /api/users/me` (surfaced on the Dashboard as **Delete account**) permanently deletes the account and every row that references it — listening history, playlists, taste snapshots, recommendations, feedback, and the encrypted Spotify token — via cascading foreign keys, then ends the session. It cannot revoke Spotify's own OAuth consent grant (Spotify's Web API has no endpoint for an app to do that on a user's behalf — see `docs/security-oauth.md`); the same UI links directly to Spotify's own [app-access settings](https://www.spotify.com/account/apps/) for that separate step.

## License

MIT — see [`LICENSE`](LICENSE).
