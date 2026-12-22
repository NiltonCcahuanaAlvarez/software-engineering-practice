package com.example.reservations.infrastructure.adapter.out.airport;
import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.application.port.out.AirportCatalog;
import com.example.reservations.infrastructure.adapter.out.cache.MemoryAirportExistenceCache;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.*;
import static org.assertj.core.api.Assertions.*;

class CachingAirportCatalogStaleTest {
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-11-07T00:00:00Z"));
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now.get(); }
    };
    private final MemoryAirportExistenceCache memory = new MemoryAirportExistenceCache(clock, Duration.ofMinutes(5), Duration.ofSeconds(30), 100);
    private final AtomicReference<Supplier<Boolean>> origin = new AtomicReference<>(() -> true);
    private final List<String> fallbacks = new ArrayList<>();
    private final CachingAirportCatalog catalog = new CachingAirportCatalog((AirportCatalog) code -> origin.get().get(),
            memory, clock, Duration.ofHours(2), 10, fallbacks::add);

    private void originFails(ExternalCatalogException.Kind kind, Integer status) {
        origin.set(() -> { throw new ExternalCatalogException(kind, status); });
    }
    private void pass(Duration d) { now.set(now.get().plus(d)); }

    @Test void aKnownCityIsServedFromStaleDataWhenTheOriginFailsAndIsDeclared() {
        assertThat(catalog.exists("LIM")).isTrue();
        pass(Duration.ofMinutes(10)); // la caché normal venció; el dato viejo (2 h) sigue vigente
        originFails(CIRCUIT_OPEN, null);
        var response = new MockHttpServletResponse();
        try (var scope = RequestBudget.open(Duration.ofSeconds(4), response)) {
            assertThat(catalog.exists("LIM")).isTrue();
        }
        assertThat(fallbacks).containsExactly("circuit_open");
        assertThat(response.getHeader(RequestBudget.DEGRADED_HEADER)).isEqualTo("airport-catalog");
    }

    @Test void theReasonIsReportedPerKindOfFailure() {
        catalog.exists("LIM"); pass(Duration.ofMinutes(10));
        originFails(TRANSPORT, null); catalog.exists("LIM");
        originFails(SATURATED, null); catalog.exists("LIM");
        originFails(DEADLINE, null); catalog.exists("LIM");
        originFails(SERVER_ERROR, 503); catalog.exists("LIM");
        assertThat(fallbacks).containsExactly("error", "saturated", "deadline", "error");
    }

    @Test void staleDataNeverRefreshesTheNormalCache() {
        catalog.exists("LIM"); pass(Duration.ofMinutes(10));
        originFails(TRANSPORT, null);
        catalog.exists("LIM");
        assertThat(memory.get("LIM")).isEmpty(); // el TTL normal no se renueva con un dato que no se verificó
    }

    @Test void anOldNegativeIsNeverServedBecauseItWouldRejectALegitimateBooking() {
        origin.set(() -> false);
        assertThat(catalog.exists("XXX")).isFalse();
        pass(Duration.ofMinutes(10));
        originFails(TRANSPORT, null);
        assertThatThrownBy(() -> catalog.exists("XXX")).isInstanceOfSatisfying(ExternalCatalogException.class, e -> assertThat(e.kind()).isEqualTo(TRANSPORT));
        assertThat(fallbacks).isEmpty();
    }

    @Test void aCityNeverVerifiedByThisInstanceHasNoFallback() {
        originFails(TRANSPORT, null);
        assertThatThrownBy(() -> catalog.exists("CUZ")).isInstanceOf(ExternalCatalogException.class);
        assertThat(fallbacks).isEmpty();
    }

    @Test void staleDataExpiresAfterItsTtl() {
        catalog.exists("LIM");
        pass(Duration.ofHours(2));
        originFails(TRANSPORT, null);
        assertThatThrownBy(() -> catalog.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
    }

    @Test void aCityThatTurnsOutNotToExistIsForgottenImmediately() {
        catalog.exists("LIM"); pass(Duration.ofMinutes(10));
        origin.set(() -> false);
        assertThat(catalog.exists("LIM")).isFalse();
        pass(Duration.ofMinutes(10));
        originFails(TRANSPORT, null);
        assertThatThrownBy(() -> catalog.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
    }

    @Test void credentialOrRouteErrorsAndInvalidBodiesAreNotMaskedByStaleData() {
        catalog.exists("LIM"); pass(Duration.ofMinutes(10));
        originFails(CLIENT_ERROR, 401);
        assertThatThrownBy(() -> catalog.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
        originFails(INVALID_RESPONSE, 200);
        assertThatThrownBy(() -> catalog.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
        assertThat(fallbacks).isEmpty();
    }

    @Test void explicitInvalidationAlsoDropsTheStaleEntry() {
        catalog.exists("LIM"); pass(Duration.ofMinutes(10));
        catalog.invalidate("LIM");
        originFails(TRANSPORT, null);
        assertThatThrownBy(() -> catalog.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
    }

    @Test void staleDataIsBoundedByItsCapacity() {
        var small = new CachingAirportCatalog((AirportCatalog) code -> origin.get().get(), memory, clock, Duration.ofHours(2), 1, fallbacks::add);
        small.exists("LIM"); small.exists("CUZ"); // CUZ desplaza a LIM del almacén de dato viejo
        pass(Duration.ofMinutes(10));
        originFails(TRANSPORT, null);
        assertThat(small.exists("CUZ")).isTrue();
        assertThatThrownBy(() -> small.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
    }

    @Test void withoutAnyRequestThereIsNoHeaderAndNothingBreaks() {
        catalog.exists("LIM"); pass(Duration.ofMinutes(10));
        originFails(TRANSPORT, null);
        assertThat(catalog.exists("LIM")).isTrue();
    }

    @Test void staleDataCanBeDisabled() {
        var disabled = new CachingAirportCatalog((AirportCatalog) code -> origin.get().get(), memory, clock, Duration.ZERO, 1, fallbacks::add);
        disabled.exists("LIM"); pass(Duration.ofMinutes(10));
        originFails(TRANSPORT, null);
        assertThatThrownBy(() -> disabled.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
        assertThatIllegalArgumentException().isThrownBy(() -> new CachingAirportCatalog(code -> true, memory, clock, Duration.ofHours(1), 0, fallbacks::add));
    }
}
