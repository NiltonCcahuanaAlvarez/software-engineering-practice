package com.example.reservations.infrastructure.observability;

import com.example.reservations.application.port.out.ReservationStore;
import com.example.reservations.domain.model.Reserva;
import com.example.reservations.domain.model.ReservationEvent;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Optional;

/**
 * Mide la escritura y las lecturas de la petición como tramos del plazo y cuenta los hechos confirmados en base
 * (docs/19-observabilidad.md §4.3). {@code reservations.events.recorded} cuenta eventos escritos, no respuestas HTTP: una
 * repetición idempotente devuelve 201 sin escribir nada.
 */
public final class ObservedReservationStore implements ReservationStore {
    private final ReservationStore delegate;
    private final MeterRegistry meters;

    public ObservedReservationStore(ReservationStore delegate, MeterRegistry meters) { this.delegate = delegate; this.meters = meters; }

    @Override public Optional<Reserva> findById(Long id) {
        long started = System.nanoTime();
        try { return delegate.findById(id); }
        finally { RequestBudget.chargeStage(RequestBudget.Stage.READS, System.nanoTime() - started); }
    }
    @Override public Optional<Reserva> findByIdempotencyKey(Long usuarioId, String idempotencyKey) {
        long started = System.nanoTime();
        try {
            Optional<Reserva> found = delegate.findByIdempotencyKey(usuarioId, idempotencyKey);
            // Una clave ya usada: repetición legítima o conflicto; ambas cosas las distingue el servicio.
            if (found.isPresent()) meters.counter("reservations.idempotency.hits").increment();
            return found;
        } finally { RequestBudget.chargeStage(RequestBudget.Stage.READS, System.nanoTime() - started); }
    }
    @Override public Reserva saveWithEvent(Reserva reservation, long expectedVersion, ReservationEvent event) {
        long started = System.nanoTime();
        Reserva saved;
        try { saved = delegate.saveWithEvent(reservation, expectedVersion, event); }
        finally { RequestBudget.chargeStage(RequestBudget.Stage.WRITE, System.nanoTime() - started); }
        meters.counter("reservations.events.recorded", "type", event.type().name().toLowerCase(java.util.Locale.ROOT)).increment();
        return saved;
    }
}
