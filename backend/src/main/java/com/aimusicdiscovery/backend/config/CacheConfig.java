package com.aimusicdiscovery.backend.config;

import java.util.concurrent.TimeUnit;

import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.github.benmanes.caffeine.cache.Caffeine;

/**
 * Single named cache, "tasteProfile" (Stage 13) - requirements.md's
 * Performance NFR calls for the taste profile to be cached "for a bounded
 * TTL". 5 minutes bounds staleness after fresh listening activity while
 * still collapsing the same-page-load duplicate computation between
 * GET /api/taste/profile and GET /api/taste/genres (TasteDna.tsx fetches
 * both on mount, and both call TasteAnalysisService.getProfile()).
 * In-process (Caffeine), not Redis - single-instance deployment, see
 * recommendation-design.md's caching-decision note for the full reasoning.
 */
@Configuration
@EnableCaching
public class CacheConfig {

    public static final String TASTE_PROFILE_CACHE = "tasteProfile";

    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager manager = new CaffeineCacheManager(TASTE_PROFILE_CACHE);
        manager.setCaffeine(Caffeine.newBuilder()
            .expireAfterWrite(5, TimeUnit.MINUTES)
            .maximumSize(1000)
            // Exposes cache.gets/cache.puts/cache.evictions (hit/miss ratio
            // included) via /actuator/metrics - otherwise Micrometer only
            // sees cache.size, which can't show whether the cache is
            // actually doing anything.
            .recordStats());
        return manager;
    }
}
