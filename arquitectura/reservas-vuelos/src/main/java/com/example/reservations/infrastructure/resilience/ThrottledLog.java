package com.example.reservations.infrastructure.resilience;

import org.slf4j.Logger;
import org.slf4j.event.Level;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Aviso con límite de frecuencia por clave. Un fallo que se repite cada pocos segundos (un planificador, un consumidor, un
 * actor que insiste con un token inválido, 50 peticiones por segundo contra una base caída) debe dejar rastro sin inundar el
 * registro: la primera ocurrencia siempre se escribe y las siguientes sólo después de {@code interval}. El número de
 * repeticiones lo cuenta la métrica y, además, <b>el siguiente registro que sí se escribe dice cuántos se suprimieron</b>
 * ({@code suppressed}), para que quien lee el log sepa que no era un único evento.
 *
 * <p>El registro es estructurado (docs/19-observabilidad.md §1): el mensaje es una frase constante y los datos van como
 * pares clave-valor, empezando por {@code event}. La tabla de claves está acotada: si llega a {@value #MAX_KEYS} se vacía,
 * de modo que una fuente de claves no acotada (un actor por intento) no puede agotar la memoria.
 */
public final class ThrottledLog {
    static final int MAX_KEYS = 10_000;
    private record State(AtomicLong lastNanos, AtomicLong suppressed) { }
    private final Logger log;
    private final long intervalNanos;
    private final LongSupplier nanos;
    private final ConcurrentMap<String, State> states = new ConcurrentHashMap<>();

    public ThrottledLog(Logger log, Duration interval) { this(log, interval, System::nanoTime); }
    ThrottledLog(Logger log, Duration interval, LongSupplier nanos) {
        this.log = log;
        this.intervalNanos = interval.toNanos();
        this.nanos = nanos;
    }

    /**
     * @param keyValues pares nombre, valor, nombre, valor… (cantidad par)
     * @return true si el registro se escribió; false si se suprimió por frecuencia.
     */
    public boolean log(Level level, String key, String event, String message, Object... keyValues) {
        long skipped = permit(key);
        if (skipped < 0) return false;
        var builder = log.atLevel(level).addKeyValue("event", event);
        for (int i = 0; i + 1 < keyValues.length; i += 2) builder = builder.addKeyValue(String.valueOf(keyValues[i]), keyValues[i + 1]);
        if (skipped > 0) builder = builder.addKeyValue("suppressed", skipped);
        builder.log(message);
        return true;
    }

    /** @return -1 si se debe suprimir; si no, cuántos registros de esta clave se suprimieron desde el último escrito. */
    private long permit(String key) {
        long now = nanos.getAsLong();
        if (states.size() >= MAX_KEYS) states.clear();
        State state = states.computeIfAbsent(key, k -> new State(new AtomicLong(Long.MIN_VALUE), new AtomicLong()));
        long previous = state.lastNanos().get();
        if (previous != Long.MIN_VALUE && now - previous < intervalNanos) {
            state.suppressed().incrementAndGet();
            return -1;
        }
        state.lastNanos().set(now);
        return state.suppressed().getAndSet(0);
    }
}
