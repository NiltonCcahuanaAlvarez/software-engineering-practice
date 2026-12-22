package com.example.reservations.infrastructure.adapter.out.airport;
import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.application.port.out.AirportCatalog;
import com.example.reservations.infrastructure.adapter.out.cache.AirportExistenceCache;
import com.example.reservations.infrastructure.adapter.out.cache.MemoryAirportExistenceCache;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.*;
import static org.assertj.core.api.Assertions.*;

/**
 * Auditoría H5: el presupuesto de tiempo es de cada petición, no de la carga compartida. Reproduce los escenarios medidos
 * en el experimento X1 (waiter con presupuesto sano que heredaba DEADLINE; waiter con 1,0 s que esperaba 1,6 s).
 */
class CachingAirportCatalogCoalescingTest {
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    @AfterEach void stop() { pool.shutdownNow(); }

    /** Caché que nunca retiene nada: cada consulta llega al origen, pero el dato viejo sí se recuerda. */
    private static final AirportExistenceCache NO_CACHE = new AirportExistenceCache() {
        @Override public Optional<Boolean> get(String code) { return Optional.empty(); }
        @Override public void put(String code, boolean exists) { }
        @Override public void invalidate(String code) { }
        @Override public long size() { return 0; }
        @Override public long evictions() { return 0; }
    };
    private static void await(CountDownLatch latch) {
        try { if (!latch.await(10, TimeUnit.SECONDS)) throw new AssertionError("prueba detenida"); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
    }
    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
    /** Ejecuta la consulta en otro hilo con (o sin) presupuesto propio; devuelve el valor o la excepción lanzada. */
    private Future<Object> lookup(CachingAirportCatalog catalog, Duration budget, MockHttpServletResponse response) {
        return pool.submit(() -> {
            if (budget == null) { try { return (Object) catalog.exists("LIM"); } catch (RuntimeException e) { return e; } }
            try (var scope = RequestBudget.open(budget, response)) { return (Object) catalog.exists("LIM"); }
            catch (RuntimeException e) { return e; }
        });
    }
    private static MemoryAirportExistenceCache memory() {
        return new MemoryAirportExistenceCache(Clock.systemUTC(), Duration.ofMinutes(5), Duration.ofSeconds(30), 10);
    }

    @Test void aWaiterWithAHealthyBudgetTakesOverWhenTheLoaderRanOutOfItsOwnDeadline() throws Exception {
        var calls = new AtomicInteger();
        var loaderInside = new CountDownLatch(1); var release = new CountDownLatch(1);
        AirportCatalog origin = code -> {
            if (calls.incrementAndGet() == 1) { loaderInside.countDown(); await(release); throw new ExternalCatalogException(DEADLINE, null); }
            return true;
        };
        var catalog = new CachingAirportCatalog(origin, memory());
        var loader = lookup(catalog, Duration.ofMillis(1500), null);
        await(loaderInside);
        var waiter = lookup(catalog, Duration.ofSeconds(4), null);
        sleep(200); // el waiter ya está esperando la carga ajena
        release.countDown();
        assertThat(loader.get(5, TimeUnit.SECONDS)).isInstanceOfSatisfying(ExternalCatalogException.class, e -> assertThat(e.kind()).isEqualTo(DEADLINE));
        assertThat(waiter.get(5, TimeUnit.SECONDS)).as("antes de la corrección heredaba DEADLINE").isEqualTo(true);
        assertThat(calls.get()).as("el waiter cargó por su cuenta").isEqualTo(2);
    }

    @Test void aWaiterNeverWaitsBeyondItsOwnDeadline() throws Exception {
        var loaderInside = new CountDownLatch(1);
        AirportCatalog slow = code -> { loaderInside.countDown(); sleep(1600); return true; };
        var catalog = new CachingAirportCatalog(slow, memory());
        var loader = lookup(catalog, null, null);
        await(loaderInside);
        // 1,8 s de plazo − 1,25 s reservados = 0,55 s utilizables, frente a una carga que tarda 1,6 s.
        var waiter = pool.submit(() -> {
            try (var scope = RequestBudget.open(Duration.ofMillis(1800), null)) {
                long started = System.nanoTime();
                Object outcome;
                try { outcome = catalog.exists("LIM"); } catch (RuntimeException e) { outcome = e; }
                return new Object[]{outcome, (System.nanoTime() - started) / 1_000_000};
            }
        });
        Object[] result = waiter.get(5, TimeUnit.SECONDS);
        assertThat(result[0]).isInstanceOfSatisfying(ExternalCatalogException.class, e -> assertThat(e.kind()).isEqualTo(DEADLINE));
        assertThat((Long) result[1]).as("antes esperaba 1617 ms con 1000 ms de plazo").isLessThan(1_500);
        assertThat(loader.get(5, TimeUnit.SECONDS)).isEqualTo(true); // la carga ajena no se ve afectada
    }

    @Test void aWaiterThatRunsOutOfTimeGetsStaleDataWhenThisInstanceKnowsTheCityAndTheResponseIsMarked() throws Exception {
        var fallbacks = new ArrayList<String>();
        var slowNow = new java.util.concurrent.atomic.AtomicBoolean();
        var loaderInside = new CountDownLatch(1);
        AirportCatalog origin = code -> {
            if (slowNow.get()) { loaderInside.countDown(); sleep(1600); }
            return true;
        };
        var catalog = new CachingAirportCatalog(origin, NO_CACHE, Clock.systemUTC(), Duration.ofHours(2), 10, fallbacks::add);
        assertThat(catalog.exists("LIM")).isTrue(); // la instancia verifica LIM como existente
        slowNow.set(true);
        var loader = lookup(catalog, null, null);
        await(loaderInside);
        var response = new MockHttpServletResponse();
        var waiter = lookup(catalog, Duration.ofMillis(1800), response);
        assertThat(waiter.get(5, TimeUnit.SECONDS)).isEqualTo(true);
        assertThat(fallbacks).containsExactly("deadline");
        assertThat(response.getHeader(RequestBudget.DEGRADED_HEADER)).isEqualTo("airport-catalog");
        loader.get(5, TimeUnit.SECONDS);
    }

    @Test void aFailureOfTheOriginItselfIsStillSharedWithEveryWaiter() throws Exception {
        var calls = new AtomicInteger();
        var loaderInside = new CountDownLatch(1); var release = new CountDownLatch(1);
        var failure = new ExternalCatalogException(TRANSPORT, null);
        AirportCatalog origin = code -> { calls.incrementAndGet(); loaderInside.countDown(); await(release); throw failure; };
        var catalog = new CachingAirportCatalog(origin, memory());
        var loader = lookup(catalog, Duration.ofSeconds(4), null);
        await(loaderInside);
        var waiter = lookup(catalog, Duration.ofSeconds(4), null);
        sleep(200);
        release.countDown();
        assertThat(loader.get(5, TimeUnit.SECONDS)).isSameAs(failure);
        assertThat(waiter.get(5, TimeUnit.SECONDS)).as("fallo del origen: se comparte, no se repite la carga").isSameAs(failure);
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test void withoutARequestBudgetAWaiterStillWaitsForTheLoader() throws Exception {
        var loaderInside = new CountDownLatch(1);
        AirportCatalog slow = code -> { loaderInside.countDown(); sleep(400); return true; };
        var catalog = new CachingAirportCatalog(slow, memory());
        var loader = lookup(catalog, null, null);
        await(loaderInside);
        var waiter = lookup(catalog, null, null);
        assertThat(waiter.get(5, TimeUnit.SECONDS)).isEqualTo(true);
        assertThat(loader.get(5, TimeUnit.SECONDS)).isEqualTo(true);
    }

    @Test void aLoaderWithStaleDataAnswersItsOwnRequestButDoesNotForceStaleOnWaitersThatCouldLoad() throws Exception {
        var calls = new AtomicInteger();
        var loaderInside = new CountDownLatch(1); var release = new CountDownLatch(1);
        AirportCatalog origin = code -> {
            int n = calls.incrementAndGet();
            if (n == 1) return true;                                 // 1.ª consulta: la instancia aprende que LIM existe
            if (n == 2) { loaderInside.countDown(); await(release); throw new ExternalCatalogException(DEADLINE, null); }
            return true;                                              // el relevo del waiter sí consulta al origen
        };
        var fallbacks = new ArrayList<String>();
        var catalog = new CachingAirportCatalog(origin, NO_CACHE, Clock.systemUTC(), Duration.ofHours(2), 10, fallbacks::add);
        assertThat(catalog.exists("LIM")).isTrue();
        var loader = lookup(catalog, Duration.ofMillis(1500), null);
        await(loaderInside);
        var waiter = lookup(catalog, Duration.ofSeconds(4), null);
        sleep(200);
        release.countDown();
        assertThat(loader.get(5, TimeUnit.SECONDS)).as("el cargador usa su dato viejo").isEqualTo(true);
        assertThat(waiter.get(5, TimeUnit.SECONDS)).isEqualTo(true);
        assertThat(calls.get()).as("el waiter verificó con el origen en lugar de heredar el dato viejo").isEqualTo(3);
        assertThat(fallbacks).containsExactly("deadline"); // sólo el cargador usó dato viejo
    }
}
