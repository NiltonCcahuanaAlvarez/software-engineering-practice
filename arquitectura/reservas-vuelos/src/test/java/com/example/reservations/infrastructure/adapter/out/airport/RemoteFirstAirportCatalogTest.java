package com.example.reservations.infrastructure.adapter.out.airport;

import com.example.reservations.application.exception.ExternalCatalogException;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RemoteFirstAirportCatalogTest {
    Clock clock = Clock.fixed(Instant.parse("2026-11-02T00:00:00Z"), ZoneOffset.UTC);
    CityLookupCache cache = new CityLookupCache(clock, Duration.ofMinutes(5), 10);
    @Test void alwaysCallsApiFirstAndEmptySuccessReplacesPositiveCache() {
        CityLookupClient remote = mock(CityLookupClient.class);
        when(remote.exists("LIM")).thenReturn(true, false).thenThrow(new ExternalCatalogException(SERVER_ERROR, 503));
        var catalog = new RemoteFirstAirportCatalog(remote, cache, 2);
        assertThat(catalog.exists("LIM")).isTrue();
        assertThat(catalog.exists("LIM")).isFalse();
        assertThat(catalog.exists("LIM")).isFalse();
        verify(remote, times(3)).exists("LIM");
    }
    @Test void onlyTechnicalTransientFailuresPermitCachedFallback() {
        cache.put("LIM", true);
        for (var kind : new ExternalCatalogException.Kind[]{SERVER_ERROR, TRANSPORT}) {
            var failure = new ExternalCatalogException(kind, null);
            var catalog = new RemoteFirstAirportCatalog(code -> { throw failure; }, cache, 2);
            assertThat(catalog.exists("LIM")).isTrue();
            assertThatThrownBy(() -> catalog.exists("CUZ")).isSameAs(failure);
        }
        for (var kind : new ExternalCatalogException.Kind[]{CLIENT_ERROR, INVALID_RESPONSE}) {
            var failure = new ExternalCatalogException(kind, 400);
            var catalog = new RemoteFirstAirportCatalog(code -> { throw failure; }, cache, 2);
            assertThatThrownBy(() -> catalog.exists("LIM")).isSameAs(failure);
        }
    }
    @Test void expiryIsStrictAndNeitherFallbackNorReadExtendsTtl() {
        Clock moving = mock(Clock.class);
        Instant now = clock.instant();
        when(moving.instant()).thenReturn(now);
        var expiring = new CityLookupCache(moving, Duration.ofSeconds(10), 2);
        expiring.put("LIM", true);
        var failure = new ExternalCatalogException(TRANSPORT, null);
        var catalog = new RemoteFirstAirportCatalog(code -> { throw failure; }, expiring, 1);
        when(moving.instant()).thenReturn(now.plusSeconds(9));
        assertThat(catalog.exists("LIM")).isTrue();
        when(moving.instant()).thenReturn(now.plusSeconds(10));
        assertThatThrownBy(() -> catalog.exists("LIM")).isSameAs(failure);
        assertThat(expiring.get("LIM")).isEmpty();
    }
    @Test void cacheHasBoundedCapacityAndReplacesExistingKeys() {
        var small = new CityLookupCache(clock, Duration.ofMinutes(1), 2);
        small.put("LIM", true); small.put("CUZ", true); small.put("LIM", false); small.put("AQP", true);
        assertThat(small.get("CUZ")).isEmpty();
        assertThat(small.get("LIM")).contains(false);
        assertThat(small.get("AQP")).contains(true);
    }
    @Test void saturationDoesNotQueueAndPermitsAreReleased() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var catalog = new RemoteFirstAirportCatalog(code -> {
            calls.incrementAndGet(); entered.countDown();
            try { if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("test stalled"); }
            catch (InterruptedException ex) { throw new AssertionError(ex); }
            return true;
        }, cache, 1);
        cache.put("CUZ", false);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> catalog.exists("LIM"));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(catalog.exists("CUZ")).isFalse();
                assertThatThrownBy(() -> catalog.exists("AQP")).isInstanceOfSatisfying(ExternalCatalogException.class,
                        ex -> assertThat(ex.kind()).isEqualTo(SATURATED));
                assertThat(calls.get()).isEqualTo(1);
            } finally { release.countDown(); }
            assertThat(first.get(5, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(catalog.exists("AQP")).isTrue();
        assertThat(calls.get()).isEqualTo(2);
    }
    @Test void failedCallsReleasePermitsAndInvalidLimitsAreRejected() {
        var remote = mock(CityLookupClient.class);
        when(remote.exists("LIM")).thenThrow(new ExternalCatalogException(CLIENT_ERROR, 401)).thenReturn(true);
        var catalog = new RemoteFirstAirportCatalog(remote, cache, 1);
        assertThatThrownBy(() -> catalog.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
        assertThat(catalog.exists("LIM")).isTrue();
        assertThatIllegalArgumentException().isThrownBy(() -> new RemoteFirstAirportCatalog(remote, cache, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new CityLookupCache(clock, Duration.ZERO, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new CityLookupCache(clock, Duration.ofSeconds(1), 0));
    }
}
