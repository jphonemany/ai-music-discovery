# Resume / Portfolio Bullets

Draft bullets for a resume "Projects" section or LinkedIn post. Pick 3-5 depending on space; the numbers are real, pulled from `docs/roadmap.md`'s status line and `docs/project-metrics.md` - update them if the project changes after this was written (Stage 14).

## Full set (pick from these)

- Built a full-stack AI music discovery app (React/TypeScript, Spring Boot, FastAPI, PostgreSQL) across 14 shipped stages, each verified live against a real Spotify account rather than stopping at passing tests.
- Designed and implemented a hybrid recommendation engine from scratch after confirming Spotify had deprecated the standard `recommendations`/`audio-features`/`related-artists` APIs for new consumers - rebuilt similarity/discovery scoring on Last.fm tag data and locally computed sentence-transformer embeddings instead of relying on those endpoints.
- Implemented Spotify's OAuth 2.0 Authorization Code + PKCE flow by hand (not a framework autoconfig), including server-side state/PKCE validation, duplicate-callback replay protection, and AES-256-GCM token encryption at rest.
- Built an LLM-explanation pipeline (local Ollama) constrained to only the evidence computed during ranking, with a separate post-hoc validator that rejects any output referencing an artist outside the user's actual known-artist list - a concrete hallucination guardrail, not just a prompt instruction.
- Grew backend test coverage from 0 to 209 JUnit tests and Python coverage to 88 pytest tests across repository, service, controller, and FastAPI-route layers, including dedicated Testcontainers-alternative integration tests against a real Postgres instance for jsonb-backed entities.
- Added application-level caching (Caffeine, `functools.lru_cache`, a hand-rolled TTL cache) after measuring real endpoint latency via Spring Boot Actuator/Micrometer - documented a genuine ~300x cache-hit speedup on one endpoint and an honest account of what a live measurement session did and didn't cleanly prove.
- Diagnosed and fixed a live production-style deadlock: a concurrency fix for a race condition introduced a JVM-monitor/DB-row-lock deadlock between two threads acquiring locks in opposite orders, found via `jstack` thread-dump analysis and fixed by removing the lock entirely in favor of an isolated-transaction insert-then-retry pattern.
- Implemented a full account-deletion workflow (cascading delete across 8 foreign-key relationships, session invalidation, explicit guidance on revoking third-party OAuth consent) matching a documented data-privacy requirement.

## Condensed (3-bullet version)

- Built and shipped a full-stack AI music recommendation platform (React/TS, Spring Boot, FastAPI, PostgreSQL) across 14 stages, each independently verified against a real third-party API rather than mocked data alone - 209 backend + 88 Python tests, real measured caching wins documented against live Actuator metrics.
- Designed a hybrid recommendation/explanation engine around a mid-project discovery that Spotify's own recommendation APIs were deprecated for new developers - rebuilt similarity scoring on Last.fm data and local embeddings, with an LLM-explanation pipeline that's hallucination-checked post-hoc against the user's real listening history.
- Implemented Spotify OAuth 2.0 (Authorization Code + PKCE) by hand with encrypted token storage, diagnosed and fixed a live JVM/database deadlock via thread-dump analysis, and built a full account-deletion workflow satisfying a documented data-privacy requirement.

## One-liner (for a summary/headline)

Full-stack AI music discovery app (React, Spring Boot, FastAPI) built around real Spotify API constraints - hybrid recommendation engine, hallucination-checked LLM explanations, hand-rolled OAuth+PKCE, 297 tests, measured caching wins.
