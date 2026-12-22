package com.example.reservations.infrastructure.resilience;

import java.time.Duration;

/**
 * Parámetros de un circuit breaker. {@code window} son segundos si la ventana es temporal, o llamadas si es por conteo.
 * Los porcentajes están en 1..100.
 */
public record BreakerSettings(boolean timeBased, int window, int minimumCalls, float failureRate, Duration slowCall,
                              float slowRate, Duration openWait, int halfOpenCalls) {
    public BreakerSettings {
        if (window < 1 || minimumCalls < 1 || halfOpenCalls < 1
                || failureRate < 1 || failureRate > 100 || slowRate < 1 || slowRate > 100
                || slowCall == null || slowCall.isZero() || slowCall.isNegative()
                || openWait == null || openWait.isZero() || openWait.isNegative())
            throw new IllegalArgumentException("Configuración de circuit breaker inválida");
    }
}
