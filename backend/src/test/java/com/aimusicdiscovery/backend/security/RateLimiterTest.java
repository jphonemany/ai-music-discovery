package com.aimusicdiscovery.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class RateLimiterTest {

    @Test
    void tryAcquire_allowsUpToTheLimitThenBlocks() {
        RateLimiter limiter = new RateLimiter(3, Duration.ofMinutes(1));

        assertThat(limiter.tryAcquire("1.2.3.4")).isTrue();
        assertThat(limiter.tryAcquire("1.2.3.4")).isTrue();
        assertThat(limiter.tryAcquire("1.2.3.4")).isTrue();
        assertThat(limiter.tryAcquire("1.2.3.4")).isFalse();
    }

    @Test
    void tryAcquire_tracksDifferentKeysIndependently() {
        RateLimiter limiter = new RateLimiter(1, Duration.ofMinutes(1));

        assertThat(limiter.tryAcquire("1.2.3.4")).isTrue();
        assertThat(limiter.tryAcquire("1.2.3.4")).isFalse();
        // A different IP has its own bucket, unaffected by the first IP's usage.
        assertThat(limiter.tryAcquire("5.6.7.8")).isTrue();
    }

    @Test
    void tryAcquire_resetsAfterTheWindowElapses() throws InterruptedException {
        RateLimiter limiter = new RateLimiter(1, Duration.ofMillis(50));

        assertThat(limiter.tryAcquire("1.2.3.4")).isTrue();
        assertThat(limiter.tryAcquire("1.2.3.4")).isFalse();

        Thread.sleep(80);

        assertThat(limiter.tryAcquire("1.2.3.4")).isTrue();
    }
}
