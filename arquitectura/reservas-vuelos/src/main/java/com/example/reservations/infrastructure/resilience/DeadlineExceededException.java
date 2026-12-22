package com.example.reservations.infrastructure.resilience;

/** El plazo de la petición no deja presupuesto para iniciar otra llamada. Se traduce a 503 con Retry-After. */
public final class DeadlineExceededException extends RuntimeException {
    public DeadlineExceededException() { super("Plazo de la petición agotado"); }
}
