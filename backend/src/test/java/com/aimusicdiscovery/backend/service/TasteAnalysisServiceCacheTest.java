package com.aimusicdiscovery.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.aimusicdiscovery.backend.config.CacheConfig;
import com.aimusicdiscovery.backend.entity.TasteSnapshot;
import com.aimusicdiscovery.backend.entity.User;
import com.aimusicdiscovery.backend.repository.ArtistRepository;
import com.aimusicdiscovery.backend.repository.TasteSnapshotRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Unlike TasteAnalysisServiceTest (a plain `new TasteAnalysisService(...)` -
 * @Cacheable has no effect without a real Spring AOP proxy), this test boots
 * an actual application context so the caching behavior itself is verified,
 * not just assumed from the annotation being present.
 */
class TasteAnalysisServiceCacheTest {

    @Configuration
    static class TestConfig {
        @Bean
        SpotifyIngestionService ingestionService() {
            return mock(SpotifyIngestionService.class);
        }

        @Bean
        TasteSnapshotRepository tasteSnapshotRepository() {
            TasteSnapshotRepository repo = mock(TasteSnapshotRepository.class);
            when(repo.findByUserAndSnapshotDate(any(), any())).thenReturn(Optional.empty());
            when(repo.save(any(TasteSnapshot.class))).thenAnswer(inv -> inv.getArgument(0));
            return repo;
        }

        @Bean
        ArtistRepository artistRepository() {
            return mock(ArtistRepository.class);
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }

        @Bean
        TasteAnalysisService tasteAnalysisService(
            SpotifyIngestionService ingestionService, TasteSnapshotRepository tasteSnapshotRepository,
            ArtistRepository artistRepository, ObjectMapper objectMapper
        ) {
            return new TasteAnalysisService(ingestionService, tasteSnapshotRepository, artistRepository, objectMapper);
        }
    }

    private AnnotationConfigApplicationContext context;
    private TasteAnalysisService service;
    private SpotifyIngestionService ingestionService;
    private User user;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigApplicationContext(CacheConfig.class, TestConfig.class);
        service = context.getBean(TasteAnalysisService.class);
        ingestionService = context.getBean(SpotifyIngestionService.class);

        user = new User("spotify-user-1");
        user.setId(1L);
        when(ingestionService.syncTopArtists(user, "medium_term")).thenReturn(List.of());
        when(ingestionService.syncTopTracks(user, "medium_term")).thenReturn(List.of());
        when(ingestionService.syncRecentlyPlayed(user)).thenReturn(List.of());
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void getProfile_secondCallForTheSameUserIsServedFromCache_ingestionOnlyRunsOnce() {
        service.getProfile(user);
        service.getProfile(user);

        verify(ingestionService, times(1)).syncTopArtists(user, "medium_term");
    }

    @Test
    void getProfile_differentUsersAreNotConflated_eachGetsItsOwnCacheEntry() {
        User otherUser = new User("spotify-user-2");
        otherUser.setId(2L);
        when(ingestionService.syncTopArtists(otherUser, "medium_term")).thenReturn(List.of());
        when(ingestionService.syncTopTracks(otherUser, "medium_term")).thenReturn(List.of());
        when(ingestionService.syncRecentlyPlayed(otherUser)).thenReturn(List.of());

        service.getProfile(user);
        service.getProfile(otherUser);

        verify(ingestionService, times(1)).syncTopArtists(user, "medium_term");
        verify(ingestionService, times(1)).syncTopArtists(otherUser, "medium_term");
    }

    @Test
    void forceSnapshot_evictsTheCacheSoTheNextGetProfileRecomputesInsteadOfServingStaleData() {
        service.getProfile(user);
        service.forceSnapshot(user);
        service.getProfile(user);

        // getProfile, forceSnapshot (always recomputes), getProfile again
        // (cache was evicted by forceSnapshot) = 3 real computations.
        verify(ingestionService, times(3)).syncTopArtists(user, "medium_term");
    }

    @Test
    void getProfile_returnsAWorkingProfileThroughTheCacheProxy() {
        TasteProfile profile = service.getProfile(user);

        assertThat(profile).isNotNull();
    }
}
