# Development Roadmap

Status: **Stage 3 complete.** Spotify OAuth (Authorization Code + PKCE) is live: login, callback, encrypted token storage, refresh with rotation handling, session-based auth, and logout. 30 backend tests pass; the full redirect chain was verified live through to Spotify's actual login page.

| Stage | Covers | Status |
|---|---|---|
| 1 | Planning & architecture | ✅ Done |
| 2 | Repo scaffold, Docker Compose, health checks, local env | ✅ Done |
| 3 | Spotify OAuth (PKCE), token storage/refresh, security tests | ✅ Done |
| 4 | Spotify data ingestion (profile, top items, recently played, playlists, pagination, rate limits, dedup) | Next |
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

## Stage 3 notes

- Full implementation details, the flow diagram, and every deliberate trade-off (in-memory state store, disabled CSRF, session scope) are in [`docs/security-oauth.md`](security-oauth.md) — not duplicated here.
- **Spotify requires the loopback IP literal `127.0.0.1`, not `localhost`**, for non-HTTPS redirect URIs (RFC 8252). This has a real knock-on effect: the session cookie ends up scoped to whichever host the callback actually used, so the frontend's `VITE_API_BASE_URL` must also be `http://127.0.0.1:8080` — pointing it at `localhost:8080` instead would silently drop the session on every API call after login. Both `.env.example` files and `docker-compose.yml` already reflect this; documented in full in `security-oauth.md`.
- Four real bugs were caught during live verification, not just by the unit tests (worth noting since it's exactly why this stage verified against a running server, and eventually a real login, instead of stopping at `mvn test` passing):
  1. The authorize URL wasn't percent-encoded, so `URI.create()` threw on the space-separated `scope` parameter at request time — fixed with `.encode()` in `SpotifyOAuthService`, and a regression test now asserts `URI.create()` doesn't throw, not just that the URL parses leniently.
  2. `GlobalExceptionHandler`'s catch-all was swallowing exceptions without logging them, which made bug #1 invisible until logging was added — fixed by logging unhandled exceptions at `ERROR` before returning the sanitized response body.
  3. `springboot3-dotenv` was initially added as the plain `spring-dotenv` artifact, which doesn't carry Spring Boot 3's auto-configuration registration and silently did nothing — `backend/.env` was never actually being read; real environment variables (or, when neither was set, the yml defaults) won every time. Caught by deliberately booting with zero exported shell variables and a broken marker value, not by assuming the dependency worked because it compiled.
  4. **The big one, only catchable by a real login**: `localhost:5173` and `127.0.0.1:5173` are different *sites* for `SameSite=Lax` cookie purposes, even on the same machine. The login redirect (a top-level navigation) worked fine and genuinely created a session, but the Dashboard's own follow-up `/api/auth/status` call (a same-page XHR) silently lost the cookie — indistinguishable from a failed login by looking at the UI alone. Fixed by serving the frontend from `127.0.0.1:5173` too (`vite.config.ts` now sets `server.host` explicitly), with `FRONTEND_URL`/`CORS_ALLOWED_ORIGINS` updated to match everywhere. Full mechanism in `security-oauth.md`.
- `spring-boot-starter-oauth2-client` (present since the Stage 2 Initializr scaffold) was removed — this project implements the OAuth flow by hand against its own documented endpoints rather than Spring Security's autoconfigured conventions; see `security-oauth.md` for why.
- Flyway is now the schema-of-record (`db/migration/V1__init_auth_schema.sql`, `users` + `spotify_tokens`); `ddl-auto: validate` catches drift between entities and the real schema instead of silently auto-generating DDL.
- The generic Spring Initializr `BackendApplicationTests` (`@SpringBootTest` context-load smoke test) was deleted — it required a live Postgres connection with no Testcontainers setup, tested nothing meaningful, and would have failed in CI. Real full-context integration tests belong in Stage 13 alongside the rest of the test-infrastructure work.
- A real Spotify login, with the project owner's own account, was completed successfully as the final verification step (only they could do that part — entering Spotify credentials isn't something this agent does).

## Next stage preview (Stage 4)

Spotify data ingestion: profile retrieval, top artists/tracks (3 time ranges), recently played, saved tracks, playlists — with pagination, rate-limit handling, metadata persistence, and deduplication. This is where `SpotifyTokenService.getValidAccessToken()` (built in Stage 3 but unused until now) gets its first real caller.
