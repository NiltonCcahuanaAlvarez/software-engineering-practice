package com.example.reservations.infrastructure.adapter.out.airport;
import com.example.reservations.application.port.out.AirportCatalog;
import com.example.reservations.infrastructure.adapter.out.cache.*;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CachingAirportCatalogTest {
    Clock clock = mock(Clock.class);
    Instant now = Instant.parse("2026-11-02T00:00:00Z");
    MemoryAirportExistenceCache memory() {
        when(clock.instant()).thenReturn(now);
        return new MemoryAirportExistenceCache(clock, Duration.ofMinutes(5), Duration.ofSeconds(30), 2);
    }
    @Test void hitsSkipOriginAndNegativeEntriesExpireSooner() {
        var origin = mock(AirportCatalog.class);
        when(origin.exists("LIM")).thenReturn(true);
        when(origin.exists("CUZ")).thenReturn(false, true);
        var cache = new CachingAirportCatalog(origin, memory());
        assertThat(cache.exists("LIM")).isTrue(); assertThat(cache.exists("LIM")).isTrue();
        assertThat(cache.exists("CUZ")).isFalse(); assertThat(cache.exists("CUZ")).isFalse();
        verify(origin, times(1)).exists("LIM"); verify(origin, times(1)).exists("CUZ");
        when(clock.instant()).thenReturn(now.plusSeconds(30));
        assertThat(cache.exists("CUZ")).isTrue(); verify(origin, times(2)).exists("CUZ");
        assertThat(cache.exists("LIM")).isTrue(); verify(origin, times(1)).exists("LIM");
        when(clock.instant()).thenReturn(now.plusSeconds(300));
        assertThat(cache.exists("LIM")).isTrue(); verify(origin, times(2)).exists("LIM");
    }
    @Test void activeInvalidationDeletesTheCodeAndLoadsChangedOrigin() {
        var origin = mock(AirportCatalog.class);
        when(origin.exists("LIM")).thenReturn(true, false);
        var storage = memory();
        var cache = new CachingAirportCatalog(origin, storage);
        assertThat(cache.exists("LIM")).isTrue(); cache.invalidate("LIM");
        assertThat(storage.get("LIM")).isEmpty();
        assertThat(cache.exists("LIM")).isFalse();
    }
    @Test void lruCapacityMetricsAndExpiryAreObservableWithoutSensitiveValues() {
        var storage = memory();
        var metrics = new SimpleMeterRegistry();
        var cache = new ResilientAirportExistenceCache(storage, metrics, "memory");
        assertThat(cache.get("LIM")).isEmpty();
        cache.put("LIM", true); cache.put("CUZ", false); cache.get("LIM"); cache.put("AQP", true);
        assertThat(cache.get("CUZ")).isEmpty();
        assertThat(metrics.get("reservations.cache.hits").counter().count()).isEqualTo(1);
        assertThat(metrics.get("reservations.cache.misses").counter().count()).isEqualTo(2);
        assertThat(metrics.get("reservations.cache.size").gauge().value()).isEqualTo(2);
        assertThat(metrics.get("reservations.cache.evictions").functionCounter().count()).isEqualTo(1);
        cache.invalidate("LIM");
        assertThat(metrics.get("reservations.cache.invalidations").counter().count()).isEqualTo(1);
        assertThatIllegalArgumentException().isThrownBy(() -> cache.put("passenger@example.com", true));
        when(clock.instant()).thenReturn(now.plusSeconds(300));
        assertThat(cache.size()).isZero();
        assertThat(cache.evictions()).isEqualTo(2);
    }
    @Test void redisReadAndWriteFailuresDegradeToOriginWithoutCachingErrors() {
        var broken = mock(AirportExistenceCache.class);
        when(broken.get("LIM")).thenThrow(new IllegalStateException("Redis offline"));
        doThrow(new IllegalStateException("Redis offline")).when(broken).put("LIM", true);
        var metrics = new SimpleMeterRegistry();
        var origin = mock(AirportCatalog.class); when(origin.exists("LIM")).thenReturn(true);
        var catalog = new CachingAirportCatalog(origin, new ResilientAirportExistenceCache(broken, metrics, "redis"));
        assertThat(catalog.exists("LIM")).isTrue(); assertThat(catalog.exists("LIM")).isTrue();
        verify(origin, times(2)).exists("LIM");
        assertThat(metrics.get("reservations.cache.errors").counter().count()).isPositive();
        var storage = memory();
        var failure = new IllegalStateException("provider down");
        var failing = new CachingAirportCatalog(code -> { throw failure; }, storage);
        assertThatThrownBy(() -> failing.exists("LIM")).isSameAs(failure);
        assertThat(storage.get("LIM")).isEmpty();
    }
    @Test void concurrentMissesShareOneLoadAndInvalidationPreventsLateRepopulation() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var storage = memory();
        var catalog = new CachingAirportCatalog(code -> {
            calls.incrementAndGet(); entered.countDown();
            try { if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("test stalled"); }
            catch (InterruptedException ex) { throw new AssertionError(ex); }
            return true;
        }, storage);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> catalog.exists("LIM"));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                catalog.invalidate("LIM");
            } finally { release.countDown(); }
            assertThat(first.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(storage.get("LIM")).isEmpty();
            var a = executor.submit(() -> catalog.exists("LIM"));
            var b = executor.submit(() -> catalog.exists("LIM"));
            assertThat(a.get(5, TimeUnit.SECONDS)).isTrue(); assertThat(b.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(calls.get()).isEqualTo(2);
        }
    }
    @Test void aSecondConcurrentMissWaitsForTheSameRemoteRequest() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var cache = new CachingAirportCatalog(code -> {
            calls.incrementAndGet(); entered.countDown();
            try { if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("test stalled"); }
            catch (InterruptedException ex) { throw new AssertionError(ex); }
            return true;
        }, memory());
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> cache.exists("LIM"));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                var second = executor.submit(() -> cache.exists("LIM"));
                try {
                    assertThatThrownBy(() -> second.get(50, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                    assertThat(calls.get()).isEqualTo(1);
                } finally { release.countDown(); }
                assertThat(second.get(5, TimeUnit.SECONDS)).isTrue();
            } finally { release.countDown(); }
            assertThat(first.get(5, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(calls.get()).isEqualTo(1);
    }
}
