package com.aimusicdiscovery.backend.repository;

import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

/**
 * Shared base for repository-layer tests: runs the real Flyway migrations
 * (V1-V8) against a dedicated `ai_music_discovery_test` database on the same
 * local Postgres instance dev already runs (see src/test/resources/application.yml) -
 * H2 doesn't faithfully emulate the native jsonb columns several entities use
 * (TasteSnapshot, Recommendation, etc.), so an embedded database isn't a safe
 * substitute here.
 *
 * A Testcontainers-based ephemeral container was tried first (the more
 * portable, CI-friendly option) but this dev machine's Docker Desktop build
 * blocks raw Docker Engine API calls from JVM clients - `docker` CLI and
 * plain JDBC/TCP both work fine, but Testcontainers' HTTP-based docker-java
 * client got an empty/malformed stub `/info` response over every transport
 * tried (named pipe and TCP alike), regardless of DOCKER_HOST or
 * ~/.testcontainers.properties overrides. Documented in docs/roadmap.md
 * Stage 13 notes rather than sunk-cost-fixed, since the local Postgres
 * container approach below gives the same jsonb-accurate coverage.
 *
 * Requires `docker compose up postgres` (or the full stack) to be running
 * locally before these tests execute.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
public abstract class AbstractRepositoryTest {
}
