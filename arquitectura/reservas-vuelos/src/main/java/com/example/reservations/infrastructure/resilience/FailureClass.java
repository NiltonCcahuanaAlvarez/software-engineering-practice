package com.example.reservations.infrastructure.resilience;

/**
 * Clasificación ÚNICA de un fallo contra una dependencia. El circuito y el reintento no mantienen listas propias:
 * ambos preguntan a {@link FailurePolicies#classifyCatalog} y derivan su decisión de aquí.
 */
public enum FailureClass {
    /** Transitorio (timeout, conexión, 502/503/504): cuenta para el circuito y, si la operación es idempotente, se reintenta. */
    TRANSIENT(true, true),
    /** La dependencia está enferma pero repetir no ayuda (500, 429, respuesta inválida): cuenta, no se reintenta. */
    UNHEALTHY(true, false),
    /** Permanente o culpa nuestra (404, 400, 401, 403, contrato roto): ni cuenta ni se reintenta; hay que enterarse por otra vía. */
    PERMANENT(false, false),
    /** Decisión local (bulkhead lleno, circuito abierto, plazo agotado): no habla de la salud de la dependencia; va al fallback. */
    LOCAL(false, false);

    private final boolean countsForCircuit;
    private final boolean retryable;

    FailureClass(boolean countsForCircuit, boolean retryable) {
        this.countsForCircuit = countsForCircuit;
        this.retryable = retryable;
    }
    public boolean countsForCircuit() { return countsForCircuit; }
    public boolean retryable() { return retryable; }
}
