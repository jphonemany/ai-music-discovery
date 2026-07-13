# Development Roadmap

Status: **Stage 2 complete.** Frontend, backend, and recommendation-service all scaffold, build, and boot; the full request chain (frontend → backend → Postgres, recommendation-service standalone) was verified live. No business logic yet, per Stage 2's scope.

| Stage | Covers | Status |
|---|---|---|
| 1 | Planning & architecture | ✅ Done |
| 2 | Repo scaffold, Docker Compose, health checks, local env | ✅ Done |
| 3 | Spotify OAuth (PKCE), token storage/refresh, security tests | Next |
| 4 | Spotify data ingestion (profile, top items, recently played, playlists, pagination, rate limits, dedup) | Not started |
| 5 | Taste analysis (§7 formulas in `recommendation-design.md`), charts | Not started |
| 6 | Recommendation engine (§2-3), unit tests | Not started |
| 7 | Explainable recommendations (§4), Ollama integration + fallback | Not started |
| 8 | NL playlist generation (§5) | Not started |
| 9 | Save generated playlists to Spotify | Not started |
| 10 | Playlist analyzer (§8) | Not started |
| 11 | Feedback & personalization loop | Not started |
| 12 | Taste history & comparisons | Not started |
| 13 | Full test suite, caching, query optimization, metrics (`docs/project-metrics.md`) | Not started |
| 14 | Deployment docs, diagrams, screenshots, demo script, resume bullets | Not started |

## Adjustments locked in during Stage 1

1. **Spotify Development Mode only** for this build (≤25 authorized users, no Extended Quota request) — see `spotify-api-assessment.md` §4 for the compliance reasoning behind this constraint.
2. **No `audio-features`/`recommendations`/`related-artists` dependency anywhere** — confirmed deprecated; the whole recommendation/clustering design in `recommendation-design.md` is built without them from the start, not as a later workaround.
3. **AcousticBrainz dropped** from the fallback list (defunct live API); Last.fm + MusicBrainz + sentence-transformer embeddings carry that role instead.
4. **`listening_events` is explicitly snapshot-based**, not a full-history table — the UI must communicate "your data improves over time," not imply day-one completeness.
5. Two new tables (`recommendation_weights`, `playlist_analysis`, `artist_tags`) added to the original suggested schema to make weights genuinely configurable and to give the caching requirement a concrete home.

## Stage 2 notes

- Project moved from the original planning location to `C:\Users\byuch\projects\ai-music-discovery` partway through Stage 2 — the original sandboxed session path was 250+ characters deep and exceeded Windows' `MAX_PATH` (260 chars) as soon as `.git/`, Maven `target/`, or a Python venv added their own nesting. This was a hard blocker, not a preference; moving was the fix.
- Python venv for `recommendation-service` is pinned to **3.11**, not the system default 3.14, since scikit-learn/sentence-transformers/chromadb/torch compatibility with very new CPython releases is a real risk — confirmed 3.11 installs the full intended stack cleanly.
- Full `docker compose up --build` was not exercised end-to-end this stage because Docker Desktop's engine failed to come up locally (stuck after ~10 min, unrelated to this project). Verified equivalently instead: backend booted against a temporary, isolated Postgres instance (separate from any existing local Postgres service) and reached `/actuator/health`; recommendation-service booted natively and reached `/health`; frontend dev server loaded in-browser and displayed a live green "Backend (Spring Boot): UP" status pulled from the real backend. All verification processes and the temp Postgres data were torn down afterward. **Running `docker compose up --build` yourself once Docker Desktop is healthy is still a good idea before Stage 3**, to catch anything Docker-specific (e.g. Dockerfile issues) that native verification can't.

## Next stage preview (Stage 3)

Spotify OAuth: developer app registration, Authorization Code + PKCE flow, server-side state/PKCE handling, encrypted token storage and refresh, `/api/auth/*` endpoints replacing the current placeholder Login page, and the security tests (state validation, duplicate-callback protection) called for in the requirements doc.
