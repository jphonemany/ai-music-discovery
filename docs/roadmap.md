# Development Roadmap

Status: **Stage 5 complete.** Taste analysis (genre diversity, artist diversity, exploration index, familiarity, discovery rate, listening style) is computed live from real Spotify data and verified against a real account. 70 backend tests pass.

| Stage | Covers | Status |
|---|---|---|
| 1 | Planning & architecture | ✅ Done |
| 2 | Repo scaffold, Docker Compose, health checks, local env | ✅ Done |
| 3 | Spotify OAuth (PKCE), token storage/refresh, security tests | ✅ Done |
| 4 | Spotify data ingestion (profile, top items, recently played, playlists, pagination, rate limits, dedup) | ✅ Done |
| 5 | Taste analysis (§7 formulas in `recommendation-design.md`), charts | ✅ Done |
| 6 | Recommendation engine (§2-3), unit tests | Next |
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

## Stage 4 notes

- `V2__ingestion_schema.sql` adds `genres`, `artists`, `artist_genres`, `tracks`, `listening_events`, `playlists`, `playlist_tracks`. `listening_events` uses two different dedup strategies depending on `source`: `recently_played` rows dedupe on Spotify's own precise `played_at` timestamp (a real play is a real play); `top_*` rows are treated as "still in your top list as of this sync" and updated in place (one row per user/track/source) rather than accumulating — see the class comment on `ListeningEvent.Source`.
- `SpotifyApiClient` follows pagination for playlists and playlist tracks (both can genuinely be deep for a real user), but fetches top-artists/top-tracks as a single bounded page (Spotify's top-50 is already the meaningful signal; deeper pagination there wasn't worth the complexity). 429 responses are retried once if `Retry-After` is short, else surfaced as the documented `SPOTIFY_RATE_LIMITED` error.
- **Real bugs found via a real account, not just `mvn test` passing** (five, worth being honest about since this stage's debugging took far longer than the implementation):
  1. `Artist.genres` is a lazy `@ManyToMany` collection; converting `Artist → ArtistDto` happens in the controller, outside the transaction (`open-in-view: false`, a deliberate Stage 3 choice) — threw `LazyInitializationException` on the very first real request. Fixed by making `genres` `FetchType.EAGER` with `@BatchSize(20)` to avoid N+1 across a page of artists.
  2. A misdiagnosis worth recording precisely because it looked so plausible: `/me/top/artists` and `/me/top/tracks` returned 403, and it was tempting to conclude Spotify was blocking new apps from those endpoints entirely (matching the pattern from `recommendations`/`audio-features`/`related-artists` in Stage 1). That was wrong. `SpotifyApiClient` was given a "403 on top-items → treat as no data yet, return empty" fallback (kept, since it's a real and separately-documented Spotify behavior for accounts with no listening-affinity data — verified via `/me/playlists` and `/me/player/recently-played` both succeeding while top-items 403'd on the same token) - but it wasn't the actual bug.
  3. **The actual bug**: `GET /v1/artists?ids=...` (Get Several Artists, used to backfill genre data for artists only seen via a track's simplified artist reference) is marked "Deprecated" in Spotify's live docs *and* is now actively blocked (403) — a materially different finding from `/v1/artists/{id}` (single-artist), which is deprecated but still returns real data. This was only found by adding full stack-trace logging to a supposedly-4xx exception path and reading exactly which method threw. Fixed by catching 403 per-batch in `getArtistsByIds` and skipping that batch (logged at INFO) rather than failing the whole sync — consistent with genre data always being documented as a *supplementary* Spotify signal, not the primary one (Last.fm carries that role; see `spotify-api-assessment.md`).
  4. Diagnosing #3 was repeatedly confused by **session loss on every backend restart** (in-memory `HttpSession`, a Stage 3 trade-off) — several "still broken" reports back from the project owner turned out to be an unauthenticated request (plain `403` with an empty body, Spring Security's default rejection) rather than a real re-test of the fix. Resolved by explicitly confirming a fresh login (checking for the `SessionIdGeneratorBase` / "Spotify granted scopes" log lines) before trusting any subsequent test result.
  5. A `mvn -q compile` run followed later by `mvn spring-boot:run` reporting "Nothing to compile" was momentarily suspected of serving stale bytecode. It wasn't (verified by grepping the compiled `.class` file for the new string literal) — the actual causes were #3 and #4 — but a `mvn clean compile` before the final restart removed that variable from the debugging process entirely.
- Backend test count: 30 → 50 (11 for `SpotifyApiClient` incl. pagination/rate-limit/403-degradation, 4 for `SpotifyIngestionService` dedup logic, 10 for the new controllers).

## Stage 5 notes

- `V3__taste_snapshots.sql` adds `taste_snapshots`, with a unique `(user_id, snapshot_date)` index — both the automatic capture (`GET /api/taste/profile`, at most once per calendar day) and the explicit one (`POST /api/taste/snapshots`) upsert into today's row rather than creating duplicates.
- The "what does 'weighted' mean" question left open in Stage 1 is now answered concretely: reciprocal-rank weighting over medium_term top artists (`weight(rank) = (1/rank) / Σ(1/rank_i)`), with each artist's weight split evenly across its genre tags for genre weighting. Documented in `recommendation-design.md` §7 alongside the formulas themselves, not left as a separate decision log.
- All five formulas (genre diversity, artist diversity, exploration index, familiarity, discovery rate) were unit-tested against hand-computed expected values (e.g. two artists at ranks 1/2 → weights 0.667/0.333 → Shannon entropy 0.918 bits → score 92), not just "does it return *a* number" — 15 new tests in `TasteAnalysisServiceTest`.
- **A real, confirmed Spotify finding, not a bug**: verified against a real account that Spotify's top-artists/top-tracks endpoints (still functionally available, per Stage 4) now consistently return **zero genre data on every artist and zero popularity data on every track** — the deprecated-field problem noted in `spotify-api-assessment.md` isn't a someday-future removal, it's already happening in practice, even though the request itself succeeds. Genre Diversity Score and Exploration Index correctly report `null` with an explanatory note rather than fabricating a number in this case (verified live, not just unit-tested) — this is the "no fake precision" principle actually firing on a real account, and it's a big part of why Last.fm integration (already planned as the "primary" genre/mood signal, not Spotify) is now load-bearing rather than a nice-to-have for later stages.
- Listening style label is `null` (not a guess) whenever either of its two inputs (genre diversity, exploration index) is `null` — confirmed live: with both inputs missing, the UI correctly shows "Not enough data yet to determine a listening style" instead of a fabricated label built from only half its inputs.
- Artist Diversity Score and Familiarity Score don't depend on the deprecated fields at all (rank position and track-identity overlap, respectively) and computed real numbers (92 and 38 in the live test) even while genre/popularity data was entirely absent - a concrete illustration of why the scoring system was designed around several independent signals rather than one.
- Test count: 50 → 70 (15 for `TasteAnalysisService`, 5 for `TasteController`).

## Next stage preview (Stage 6)

Recommendation engine: candidate generation, content similarity, novelty/diversity scoring, and the hybrid ranking formula from `recommendation-design.md` §2-3. Given Stage 5's finding, initial candidate scoring will need to lean on Last.fm tags/similar-artists more heavily than originally assumed, since Spotify genre/popularity data can no longer be relied on as even a supplementary signal for accounts like the one used for verification.
