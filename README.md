# AI Music Discovery & Playlist Analyzer

A full-stack app that analyzes a Spotify user's listening history, explains *why* it recommends what it recommends, and builds playlists from natural-language prompts. Portfolio project — see `docs/spotify-api-assessment.md` §4 for the Spotify Developer Policy considerations that shape how this is deployed.

**Status: Stage 2 (Repository & Local Environment) complete.** Auth, data ingestion, and every feature still land in later stages — see `docs/roadmap.md`.

## Planning documents (Stage 1 output)

| Doc | Contents |
|---|---|
| [`docs/spotify-api-assessment.md`](docs/spotify-api-assessment.md) | Verified current Spotify Web API endpoint availability, deprecations, fallback data sources, required scopes, and a compliance note on Spotify's Developer Policy. **Read this first** — it drives every other doc. |
| [`docs/architecture.md`](docs/architecture.md) | System diagram, component responsibilities, key request flows (login, taste profile, recommendations, NL playlist generation, playlist analysis). |
| [`docs/requirements.md`](docs/requirements.md) | User stories, functional requirements, non-functional requirements, explicit out-of-scope list. |
| [`docs/data-model.md`](docs/data-model.md) | Entity-relationship design, adjusted from the original suggested schema based on real API constraints. |
| [`docs/api-contract.md`](docs/api-contract.md) | Draft REST API surface, error envelope, example payloads. |
| [`docs/recommendation-design.md`](docs/recommendation-design.md) | The actual math: hybrid recommendation formula, taste score formulas, playlist health score formula, clustering approach, hallucination-safe explanation generation. |
| [`docs/roadmap.md`](docs/roadmap.md) | 14-stage build plan and what changed from the original spec during planning. |

## Technology stack

- **Frontend:** React, TypeScript, Vite, React Router, Axios
- **Backend:** Java, Spring Boot, Spring Security, Spring Data JPA, Maven
- **Database:** PostgreSQL
- **Recommendation/AI service:** Python, FastAPI, scikit-learn, Sentence-Transformers, ChromaDB, Ollama (optional, local)
- **External APIs:** Spotify Web API (OAuth 2.0 Authorization Code + PKCE), Last.fm API, MusicBrainz API

## Key limitation, up front

Spotify deprecated `recommendations`, `audio-features`, and `related-artists` for new API consumers (verified live against Spotify's docs, see the assessment doc). This project does not use them at all — the recommendation engine, similarity scoring, and clustering are built from Spotify genre/popularity metadata, Last.fm tags/similar-artists, and locally computed embeddings instead. This is documented in detail, not glossed over, because it's the single biggest constraint shaping the whole design.

## Directory structure

```text
ai-music-discovery/
├── frontend/                # React + TS + Vite + React Router + Axios
├── backend/                 # Spring Boot (Maven): web, security, data-jpa, postgresql, actuator, validation, oauth2-client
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
    ├── roadmap.md
    └── project-metrics.md   # Added in Stage 13
```

## Local setup

**Prerequisites:** Docker Desktop, or locally: Node 20+, Java 17+/Maven, Python 3.11 (not 3.14 — some ML deps lag behind the newest CPython release; the venv below pins 3.11 deliberately).

### Option A — Docker Compose (recommended, matches production topology)

```bash
cp .env.example .env         # fill in SPOTIFY_CLIENT_ID/SECRET when you reach Stage 3
docker compose up --build
```

- Frontend: http://localhost:5173
- Backend: http://localhost:8080 (health: http://localhost:8080/actuator/health)
- Recommendation service: http://localhost:8000 (health: http://localhost:8000/health)
- ChromaDB: http://localhost:8001
- Postgres: localhost:5432
- Ollama (optional): `docker compose --profile ollama up --build` to include it

### Option B — run each service natively

```bash
# Frontend
cd frontend && cp .env.example .env && npm install && npm run dev

# Backend (needs Postgres running locally, e.g. via `docker compose up postgres`)
cd backend && mvn spring-boot:run

# Recommendation service
cd recommendation-service
py -3.11 -m venv .venv
.venv/Scripts/activate       # source .venv/bin/activate on macOS/Linux
pip install -r requirements.txt
cp .env.example .env
uvicorn app.main:app --reload
```

### Verifying it's wired up

Open http://localhost:5173 — the Dashboard page calls the backend's `/actuator/health` on load and shows a green/red status dot. That round trip (frontend → backend, CORS configured, both booting) is Stage 2's actual deliverable; no business features exist yet.

## Privacy (expanded in later stages)

This app requests only the Spotify scopes it uses (listed in `docs/spotify-api-assessment.md` §5), stores tokens encrypted at rest, and is intended for personal/portfolio use in Spotify Development Mode — not public distribution. A full data-collection/retention/deletion policy and delete-account workflow ship in Stage 3/14.

## License

TBD — will be finalized in Stage 14 alongside the rest of the public-facing README polish.
