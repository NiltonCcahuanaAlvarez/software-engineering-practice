package com.example.reservations.infrastructure.logging;

import org.slf4j.MDC;
import java.util.Optional;
import java.util.UUID;

/**
 * Identificador de correlación y referencia del actor en el MDC (docs/19-observabilidad.md §1.4). Todo registro lleva
 * {@code correlationId}: una petición usa el que genera {@code RequestSafetyFilter} (el mismo de {@code X-Request-ID}), un
 * ciclo de tarea programada abre uno nuevo, y el despachador y el consumidor reponen el del mensaje.
 *
 * <p>Se usa con try-with-resources y restaura el valor previo al cerrar, para que un ámbito anidado (un mensaje dentro de
 * un ciclo) no borre el del exterior ni se filtre al siguiente trabajo del mismo hilo.
 */
public final class Correlation {
    public static final String KEY = "correlationId";
    public static final String ACTOR = "actorRef";
    /** Cabecera con la que viaja el identificador de la petición hacia el catálogo (y la misma que la API devuelve al cliente). */
    public static final String OUTBOUND_HEADER = "X-Request-ID";
    /** Valor de los registros que no nacen de ningún trabajo (arranque, hilos de librerías): reconocible, no inventado. */
    public static final String NONE = "none";

    public interface Scope extends AutoCloseable { @Override void close(); }
    private static final Scope NOOP = () -> { };

    private Correlation() { }

    public static Scope open(String correlationId) { return set(KEY, correlationId); }
    /** Abre el ámbito sólo si el hilo aún no tiene correlación (el filtro interno no pisa al externo). */
    public static Scope openIfAbsent(String correlationId) { return MDC.get(KEY) == null ? open(correlationId) : NOOP; }
    /** Un ciclo de tarea programada: su propia correlación, distinta de cualquier petición. */
    public static Scope cycle() { return open(UUID.randomUUID().toString()); }
    public static Scope actor(String actorRef) { return set(ACTOR, actorRef); }

    public static Optional<String> current() { return Optional.ofNullable(MDC.get(KEY)); }
    /** La correlación vigente como UUID, si lo es (las de petición y de ciclo lo son; "none" no). */
    public static Optional<UUID> currentUuid() {
        try { return current().map(UUID::fromString); } catch (IllegalArgumentException notUuid) { return Optional.empty(); }
    }

    private static Scope set(String key, String value) {
        if (value == null) return NOOP;
        String previous = MDC.get(key);
        MDC.put(key, value);
        return () -> { if (previous == null) MDC.remove(key); else MDC.put(key, previous); };
    }
}
