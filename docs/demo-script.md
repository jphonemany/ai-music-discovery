# Demo Script

A ~6-8 minute walkthrough for presenting this project live (interview, portfolio video, or a quick screen-share). Written to be read once and internalized, not read verbatim.

## Before you start

- Have the app running (`docker compose up --build`, or the three native processes) and be logged in already, or ready to log in with your own Spotify account in front of the audience - logging in live is actually a good beat (see step 1).
- Know your own real numbers going in: check `docs/project-metrics.md` for the current cache-hit timing, and `git log --oneline | wc -l` / the roadmap's stage table for "14 stages, N commits" framing if asked about process.

## 1. Open with the constraint, not the feature list (30s)

Don't start with "I built a music recommender." Start with: *"Spotify deprecated the exact APIs most tutorials on this topic depend on - `recommendations`, `audio-features`, `related-artists` are all gone for new API consumers, and artist genres/track popularity come back empty even on endpoints that still technically work. I confirmed that empirically early on, and it reshaped the whole design: the recommendation engine, similarity scoring, and clustering are built from Last.fm tags/similar-artists and locally computed sentence-transformer embeddings instead."*

This immediately signals: real investigation happened before writing code, not just following a tutorial.

## 2. Live login (30s)

Click "Log in with Spotify," let the real OAuth consent screen happen, land back on the Dashboard signed in. Mention in passing: *"This is a hand-rolled Authorization Code + PKCE flow, not Spring Security's OAuth2Login autoconfig - full control over state/PKCE validation and duplicate-callback protection, which matters more for demonstrating understanding than a config flag would."*

## 3. Taste DNA (60-90s)

Navigate to `/taste`. Point at the scores: *"Every one of these has a documented formula in `recommendation-design.md` - genre diversity is Shannon entropy over weighted genre distribution, artist diversity is a Herfindahl index. And critically: when Spotify doesn't return the underlying data for a score, it says so explicitly instead of guessing."* (Point at a `null` score with its note, if one shows - discovery rate needing 2+ snapshots is a reliable one to have.)

Scroll to Taste History, compare two snapshots if you have them: *"This diffs two of your own actual snapshots - new/dropped genres, new/dropped top artists, resolved from Spotify artist IDs back to real names."*

## 4. Recommendations with explanations (90s)

Navigate to `/recommendations`, generate. While it's running (mention the real cost): *"This fans out to Last.fm for every seed and candidate artist - genuinely measured that at up to two minutes cold, uncached, against my own real library. I added a TTL cache this stage and verified the mechanism with unit tests, though I'm honest in my own metrics doc that a clean live before/after got muddied by restarting the service mid-session for other fixes - that kind of honesty about what's actually verified vs. assumed is a running theme."*

Once results show: click into one explanation. *"The LLM only ever sees the evidence already computed during ranking - matched seed artist, shared tags, novelty score - and is instructed not to invent anything else. A separate validator checks the output against the user's actual known-artist list before it's shown, so a hallucinated artist name gets caught, not trusted."*

Give feedback on one (e.g. "More like this"): *"That nudges this user's own per-user weight row - not the global default - by a small fixed step, clamped and renormalized to preserve the actual current total, not a hardcoded 1.0. I caught a real doc/data mismatch building that: the seeded weights summed to 0.90, not the 1.0 the design doc claimed."*

## 5. Natural-language playlist generation (60s)

Navigate to `/generate`, type a real prompt (e.g. "moody rainy day music, mostly instrumental"). Show the parsed preferences if visible, generate, regenerate one track, save to Spotify. *"Saving actually creates the playlist via the Spotify API and persists it locally - this is one of the places where a bug only showed up against the real API: Spotify silently dropped the POST body over HTTP/2, forcing HTTP/1.1 explicitly on that client."*

## 6. Playlist health analysis (45s)

Navigate to Library, pick a real playlist, analyze it. *"Duplicate/near-duplicate detection is embedding cosine similarity, genre consistency is a triangular-band score against the playlist's actual tag distribution - and this is cached by the playlist's own Spotify snapshot_id, so re-analyzing an unchanged playlist doesn't redo the work."*

## 7. Close with the process, not just the product (60s)

*"14 stages, each one shipped with real live verification against my own Spotify account before moving on - not just green tests. That caught real bugs tests alone wouldn't: a Spotify API rename mid-project that 403'd every playlist-track request, a deadlock from a concurrency fix that was worse than the bug it fixed, and in the last hardening stage, a missing request timeout that let a slow dependency hang a thread indefinitely. [Backend/Python test counts from roadmap.md's status line] tests total, and the project's own metrics doc reports real measured numbers, including the one timeout fix that didn't actually work as intended - I'd rather show that than pretend it did."*

## If asked "what would you change with more time"

Have 2-3 ready, honestly, from the project's own deferred-work notes:
- The recommendation-generation cold-path latency (60-120s+ on a fully uncached run) - `docs/project-metrics.md` names three concrete options considered and not yet built.
- Distributed rate limiting / session storage if this ever needed more than one backend instance - explicitly a single-instance trade-off today (`docs/security-oauth.md`).
- The three comparison endpoint types deferred in Stage 12 (taste short/long-term, playlist-vs-playlist, artist-vs-artist) - scoped down deliberately to ship one well rather than four shallowly.
