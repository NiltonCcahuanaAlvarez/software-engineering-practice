package com.example.reservations.infrastructure.resilience;

import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * Presupuesto de tiempo de la petición en curso (hilo actual; el MVC es síncrono). Nadie inicia una llamada si
 * queda menos de {@link #MIN_STEP}. El tramo del catálogo nunca se come la reserva de la transacción de escritura.
 * Fuera de una petición HTTP (planificador, pruebas) no hay presupuesto y todo se comporta como antes.
 */
public final class RequestBudget {
    public static final String DEGRADED_HEADER = "X-Degraded";
    /** Por debajo de este margen no se inicia ninguna llamada nueva. */
    public static final Duration MIN_STEP = Duration.ofMillis(300);
    /** 250 ms de espera por conexión + 1 s de transacción de escritura. */
    public static final Duration WRITE_RESERVE = Duration.ofMillis(1250);

    /**
     * Tiempo acumulado máximo que una petición puede pasar esperando a la caché distribuida (auditoría H7). Un itinerario
     * de 8 ciudades sin caché hace hasta 24 operaciones de 250 ms: con Redis colgado serían 6 s, más que todo el plazo.
     */
    public static final Duration CACHE_CAP = Duration.ofMillis(300);

    private static final ThreadLocal<RequestBudget> CURRENT = new ThreadLocal<>();
    private static final ThreadLocal<Duration> ATTEMPT_TIMEOUT = new ThreadLocal<>();

    private final LongSupplier nanos;
    private final long deadlineNanos;
    private final HttpServletResponse response;
    private final Set<String> degraded = new LinkedHashSet<>();
    private long cacheNanos;
    private final long[] stageNanos = new long[Stage.values().length];
    private int catalogCalls;

    private RequestBudget(Duration total, HttpServletResponse response, LongSupplier nanos) {
        this.nanos = nanos;
        this.deadlineNanos = nanos.getAsLong() + total.toNanos();
        this.response = response;
    }

    /** Alcance del presupuesto; cerrarlo siempre (try-with-resources) para no filtrar el hilo del contenedor. */
    public interface Scope extends AutoCloseable { @Override void close(); }

    public static Scope open(Duration total, HttpServletResponse response) {
        return open(total, response, System::nanoTime);
    }
    static Scope open(Duration total, HttpServletResponse response, LongSupplier nanos) {
        if (total == null || total.isZero() || total.isNegative()) throw new IllegalArgumentException("Plazo inválido");
        CURRENT.set(new RequestBudget(total, response, nanos));
        return () -> { CURRENT.remove(); ATTEMPT_TIMEOUT.remove(); };
    }

    /** Tiempo restante de la petición actual; vacío si no hay petición. Nunca negativo. */
    public static Optional<Duration> remaining() {
        RequestBudget budget = CURRENT.get();
        if (budget == null) return Optional.empty();
        return Optional.of(Duration.ofNanos(Math.max(0, budget.deadlineNanos - budget.nanos.getAsLong())));
    }

    /** Lanza si hay presupuesto y quedan menos de {@link #MIN_STEP}. Sin presupuesto no hace nada. */
    public static void checkpoint() {
        remaining().ifPresent(left -> { if (left.compareTo(MIN_STEP) < 0) throw new DeadlineExceededException(); });
    }

    /**
     * Timeout de lectura permitido para un intento contra el catálogo: el configurado, recortado a lo que queda
     * sin tocar la reserva de escritura. Vacío si ya no cabe un intento útil.
     */
    public static Optional<Duration> catalogAttemptTimeout(Duration configured) {
        Optional<Duration> left = remaining();
        if (left.isEmpty()) return Optional.of(configured);
        Duration usable = left.get().minus(WRITE_RESERVE);
        if (usable.compareTo(MIN_STEP) < 0) return Optional.empty();
        return Optional.of(usable.compareTo(configured) < 0 ? usable : configured);
    }

    /** Fija el timeout de lectura del intento en curso para que el transporte HTTP lo aplique. */
    public static Scope attemptTimeout(Duration timeout) {
        ATTEMPT_TIMEOUT.set(timeout);
        return ATTEMPT_TIMEOUT::remove;
    }
    /** Timeout del intento en curso, o null si no se fijó uno. */
    public static Duration currentAttemptTimeout() { return ATTEMPT_TIMEOUT.get(); }

    /** ¿Puede esta petición seguir esperando a la caché distribuida? Sin presupuesto (fuera de HTTP) siempre. */
    public static boolean cacheAvailable() {
        RequestBudget budget = CURRENT.get();
        return budget == null || budget.cacheNanos < CACHE_CAP.toNanos();
    }
    /** Carga a la petición actual el tiempo que acaba de gastar en la caché distribuida. */
    public static void chargeCache(long nanos) {
        RequestBudget budget = CURRENT.get();
        if (budget != null) budget.cacheNanos += Math.max(0, nanos);
    }

    /** Tramos del plazo de una petición (docs/19-observabilidad.md §4.3): lecturas previas, catálogo y transacción de escritura. */
    public enum Stage { READS, CATALOG, WRITE }

    /** Carga a la petición actual el tiempo gastado en un tramo. Sin petición (planificador, pruebas) no hace nada. */
    public static void chargeStage(Stage stage, long nanos) {
        RequestBudget budget = CURRENT.get();
        if (budget != null) budget.stageNanos[stage.ordinal()] += Math.max(0, nanos);
    }
    /** Cuenta una llamada real al origen del catálogo (no los aciertos de caché). */
    public static void countCatalogCall() {
        RequestBudget budget = CURRENT.get();
        if (budget != null) budget.catalogCalls++;
    }

    /** Lo acumulado por la petición en curso, para cerrarla en el registro de acceso y en las métricas. */
    public record Snapshot(long readsNanos, long catalogNanos, long writeNanos, int catalogCalls, java.util.List<String> degraded) {
        public long nanos(Stage stage) { return switch (stage) { case READS -> readsNanos; case CATALOG -> catalogNanos; case WRITE -> writeNanos; }; }
    }
    public static Optional<Snapshot> snapshot() {
        RequestBudget budget = CURRENT.get();
        if (budget == null) return Optional.empty();
        return Optional.of(new Snapshot(budget.stageNanos[Stage.READS.ordinal()], budget.stageNanos[Stage.CATALOG.ordinal()],
                budget.stageNanos[Stage.WRITE.ordinal()], budget.catalogCalls, java.util.List.copyOf(budget.degraded)));
    }

    /** Marca la respuesta como degradada (p. ej. se validó con un dato viejo). No miente en silencio. */
    public static void markDegraded(String source) {
        RequestBudget budget = CURRENT.get();
        if (budget == null || budget.response == null) return;
        budget.degraded.add(source);
        if (!budget.response.isCommitted()) budget.response.setHeader(DEGRADED_HEADER, String.join(",", budget.degraded));
    }
}
