package com.example.reservations.infrastructure.observability;

import com.example.reservations.application.port.out.DispatchStore;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;

/**
 * Cuenta el resultado de cada mensaje del outbox sin que {@code application} conozca Micrometer (docs/19 §4.3). Decora el
 * puerto: cada método de resultado del almacén ya es el punto exacto donde el despachador decide qué pasó con el mensaje.
 */
public final class ObservedDispatchStore implements DispatchStore {
    /** Tipos conocidos: cualquier otro valor (un mensaje malformado de fuera) es "other", así la etiqueta queda acotada. */
    static final Set<String> TYPES = Set.of("reservation.created", "reservation.modified", "reservation.cancelled", "reservation.confirmed");
    private final DispatchStore delegate;
    private final MeterRegistry meters;

    public ObservedDispatchStore(DispatchStore delegate, MeterRegistry meters) { this.delegate = delegate; this.meters = meters; }

    public static String type(String raw) { return raw != null && TYPES.contains(raw) ? raw : "other"; }

    @Override public Optional<Claim> claim(Instant now, Duration lease) { return delegate.claim(now, lease); }

    @Override public void published(Claim claim, Instant now) {
        delegate.published(claim, now);
        meters.counter("reservations.messaging.published", "type", type(claim.type()), "outcome", "ok").increment();
    }
    @Override public void failed(Claim claim, Instant nextAttempt, boolean terminal) {
        delegate.failed(claim, nextAttempt, terminal);
        if (terminal) meters.counter("reservations.messaging.dead", "reason", claim.attempts() >= 5 ? "ATTEMPTS" : "PERMANENT").increment();
        else meters.counter("reservations.messaging.published", "type", type(claim.type()), "outcome", "transient").increment();
    }
    @Override public void released(Claim claim, Instant nextAttempt) {
        delegate.released(claim, nextAttempt);
        meters.counter("reservations.messaging.published", "type", type(claim.type()), "outcome", "unavailable").increment();
    }
}
