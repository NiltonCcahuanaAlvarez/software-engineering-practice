package com.example.reservations.infrastructure.adapter.out.airport;

import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.application.port.out.AirportCatalog;
import com.example.reservations.infrastructure.adapter.out.cache.AirportExistenceCache;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.DEADLINE;

/**
 * Decorador cache-first. Coalesce cargas por código sólo en esta instancia. No cachea errores.
 *
 * <p>Stale-while-error: si el origen falla por motivos técnicos (incluye circuito abierto y plazo agotado) y esta
 * instancia verificó el código como EXISTENTE hace menos de {@code staleTtl}, se responde "existe" sin consultar. Un
 * "no existe" viejo jamás se sirve: rechazaría una reserva legítima. Cada uso se declara: métrica (onFallback),
 * y cabecera X-Degraded en la respuesta. No se escribe en la caché, de modo que el TTL normal no se renueva.
 *
 * <p>Coalescencia y plazos (auditoría H5): el presupuesto de tiempo es de cada petición, no de la carga compartida.
 * Por eso (1) quien espera una carga ajena espera, como máximo, lo que le queda a <i>su</i> petición, y (2) si el
 * cargador falló por agotar <i>su</i> plazo (DEADLINE), ese fallo no es del catálogo ni de los demás: cada waiter
 * toma el relevo y carga con su propio presupuesto. Cualquier otro fallo sí se comparte, porque es del origen.
 */
public final class CachingAirportCatalog implements AirportCatalog {
    public static final String DEGRADED_SOURCE = "airport-catalog";
    /** Veces que un waiter puede tomar el relevo de cargadores que agotaron su plazo antes de rendirse. */
    static final int MAX_TAKEOVERS = 2;
    private static final Duration MAX_WAIT = Duration.ofSeconds(30);
    private record Result(boolean exists, boolean stale) {}
    /** El cargador ajeno se quedó sin plazo: no es un fallo de este waiter ni del origen. */
    private static final class LoaderRanOutOfTime extends RuntimeException {
        final ExternalCatalogException cause;
        LoaderRanOutOfTime(ExternalCatalogException cause) { super(null, null, false, false); this.cause = cause; }
    }

    private final AirportCatalog origin;
    private final AirportExistenceCache cache;
    private final Clock clock;
    private final Duration staleTtl;
    private final int staleCapacity;
    private final Consumer<String> onFallback;
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("dependency.catalog");
    /** Una carga en curso y la correlación de la petición que la hace: las que esperan la citan en su propio registro (auditoría O-14). */
    private static final class Load extends CompletableFuture<Result> {
        final String loadedBy;
        Load(String loadedBy) { this.loadedBy = loadedBy; }
    }
    private final ConcurrentMap<String, CompletableFuture<Result>> loading = new ConcurrentHashMap<>();
    private final AtomicLong generation = new AtomicLong();
    private final Map<String, Instant> lastKnownPositive = new LinkedHashMap<>(16, .75f, true);

    public CachingAirportCatalog(AirportCatalog origin, AirportExistenceCache cache) {
        this(origin, cache, Clock.systemUTC(), Duration.ZERO, 1, reason -> {});
    }
    public CachingAirportCatalog(AirportCatalog origin, AirportExistenceCache cache, Clock clock, Duration staleTtl,
                                 int staleCapacity, Consumer<String> onFallback) {
        this.origin = java.util.Objects.requireNonNull(origin);
        this.cache = java.util.Objects.requireNonNull(cache);
        this.clock = java.util.Objects.requireNonNull(clock);
        this.staleTtl = java.util.Objects.requireNonNull(staleTtl);
        if (staleTtl.isNegative() || staleCapacity < 1) throw new IllegalArgumentException("Dato viejo inválido");
        this.staleCapacity = staleCapacity;
        this.onFallback = java.util.Objects.requireNonNull(onFallback);
    }

    @Override public boolean exists(String code) {
        var cached = cache.get(code);
        if (cached.isPresent()) return cached.get();
        for (int takeovers = 0; ; takeovers++) {
            var mine = new Load(com.example.reservations.infrastructure.logging.Correlation.current().orElse("none"));
            var running = loading.putIfAbsent(code, mine);
            if (running == null) return load(code, mine);
            try {
                return deliver(await(code, running));
            } catch (LoaderRanOutOfTime gaveUp) {
                loading.remove(code, running); // el cargador ya terminó; que no estorbe al relevo
                if (takeovers >= MAX_TAKEOVERS) return deliver(failedLookup(code, gaveUp.cause));
                cached = cache.get(code);
                if (cached.isPresent()) return cached.get();
            }
        }
    }

    /** Espera una carga ajena respetando el plazo de ESTA petición. Sin presupuesto (p. ej. fuera de HTTP) espera sin límite. */
    private Result await(String code, CompletableFuture<Result> running) {
        try {
            if (RequestBudget.remaining().isEmpty()) return running.join();
            var allowed = RequestBudget.catalogAttemptTimeout(MAX_WAIT);
            if (allowed.isEmpty()) return failedLookup(code, new ExternalCatalogException(DEADLINE, null));
            return running.get(allowed.get().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            sharedLookup(running, "shared_timeout", timeout);
            return failedLookup(code, new ExternalCatalogException(DEADLINE, null));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Espera interrumpida", interrupted);
        } catch (ExecutionException | CompletionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof ExternalCatalogException catalog && catalog.kind() == DEADLINE) throw new LoaderRanOutOfTime(catalog);
            sharedLookup(running, "shared_failure", cause);
            if (cause instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException(cause);
        }
    }

    /**
     * Esta petición esperaba una carga ajena y su resultado fue un fallo. Sin esto, el fallo quedaba registrado sólo bajo la correlación de
     * la petición que cargó y las demás no dejaban ni una línea (auditoría O-14). Está acotado: a lo sumo una por petición que esperaba
     * (≤ 64 por el límite de concurrencia) y las cargas fallidas las corta el circuito. No lleva el código de ciudad.
     */
    private static void sharedLookup(CompletableFuture<Result> running, String outcome, Throwable cause) {
        LOG.atWarn().addKeyValue("event", "dependency.call").addKeyValue("dependency", "catalog").addKeyValue("outcome", outcome)
                .addKeyValue("loadedBy", running instanceof Load load ? load.loadedBy : "unknown")
                .addKeyValue("errorClass", cause == null ? "unknown" : cause.getClass().getSimpleName())
                .log("Una carga compartida del catálogo falló");
    }

    private boolean load(String code, CompletableFuture<Result> mine) {
        long before = generation.get();
        try {
            // Cierra la carrera con una carga que terminó entre el primer miss y putIfAbsent.
            var cached = cache.get(code);
            if (cached.isPresent()) {
                mine.complete(new Result(cached.get(), false));
                return cached.get();
            }
            boolean value;
            try {
                value = origin.exists(code);
            } catch (ExternalCatalogException failure) {
                // Quedarse sin plazo es un fallo de ESTA petición: los waiters no lo heredan, cargan con su presupuesto.
                if (failure.kind() == DEADLINE) mine.completeExceptionally(failure);
                var stale = failedLookup(code, failure); // lanza si no hay dato viejo utilizable
                mine.complete(stale);                    // sin efecto si ya se completó con DEADLINE
                return deliver(stale);
            }
            remember(code, value);
            synchronized (generation) {
                if (before == generation.get()) cache.put(code, value);
            }
            mine.complete(new Result(value, false));
            return value;
        } catch (RuntimeException | Error ex) { mine.completeExceptionally(ex); throw ex; }
        finally { loading.remove(code, mine); }
    }

    /** Dato viejo si lo hay y el fallo lo permite; si no, relanza el fallo. */
    private Result failedLookup(String code, ExternalCatalogException failure) {
        if (!failure.permitsCacheFallback() || !wasPositiveRecently(code)) throw failure;
        onFallback.accept(reason(failure));
        return new Result(true, true);
    }

    private boolean deliver(Result result) {
        if (result.stale()) RequestBudget.markDegraded(DEGRADED_SOURCE);
        return result.exists();
    }

    private static String reason(ExternalCatalogException failure) {
        return switch (failure.kind()) {
            case CIRCUIT_OPEN -> "circuit_open";
            case SATURATED -> "saturated";
            case DEADLINE -> "deadline";
            default -> "error";
        };
    }

    private void remember(String code, boolean exists) {
        if (staleTtl.isZero()) return;
        synchronized (lastKnownPositive) {
            if (!exists) { lastKnownPositive.remove(code); return; }
            lastKnownPositive.put(code, clock.instant());
            if (lastKnownPositive.size() > staleCapacity) lastKnownPositive.remove(lastKnownPositive.keySet().iterator().next());
        }
    }

    private boolean wasPositiveRecently(String code) {
        if (staleTtl.isZero()) return false;
        synchronized (lastKnownPositive) {
            Instant seen = lastKnownPositive.get(code);
            if (seen == null) return false;
            if (!clock.instant().isBefore(seen.plus(staleTtl))) { lastKnownPositive.remove(code); return false; }
            return true;
        }
    }

    /** Uso interno futuro al escribir maestros; no se expone como endpoint sin seguridad. */
    public void invalidate(String code) {
        synchronized (generation) { generation.incrementAndGet(); cache.invalidate(code); }
        synchronized (lastKnownPositive) { lastKnownPositive.remove(code); }
    }
}
