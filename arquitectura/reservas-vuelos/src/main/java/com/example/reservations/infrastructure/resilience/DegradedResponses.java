package com.example.reservations.infrastructure.resilience;

import io.micrometer.core.instrument.MeterRegistry;

/**
 * Rastro obligatorio de toda respuesta degradada (etapa 18): una métrica por motivo y un aviso con límite de frecuencia.
 * El aviso lleva sólo el motivo, nunca datos de la solicitud, la reserva ni el pasajero; por eso no necesita enmascarado.
 */
public final class DegradedResponses {
    private final MeterRegistry metrics;
    private final ThrottledLog log;

    public DegradedResponses(MeterRegistry metrics, ThrottledLog log) {
        this.metrics = metrics;
        this.log = log;
    }

    /** La existencia de un aeropuerto se respondió con el último dato conocido porque el catálogo no pudo verificarla. */
    public void catalogStale(String reason) {
        metrics.counter("reservations.catalog.fallback", "reason", reason).increment();
        log.log(org.slf4j.event.Level.WARN, "catalog:" + reason, "degraded.response",
                "Respuesta degradada: existencia del aeropuerto servida con dato viejo", "dependency", "catalog", "reason", reason);
    }
}
