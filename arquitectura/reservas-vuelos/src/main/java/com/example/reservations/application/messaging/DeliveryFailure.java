package com.example.reservations.application.messaging;
public final class DeliveryFailure extends RuntimeException {
    /**
     * UNAVAILABLE: el destino no está disponible (p. ej. circuito abierto). No es un fallo del mensaje,
     * así que el despachador lo libera sin consumir un intento.
     */
    public enum Kind { TRANSIENT, PERMANENT, UNKNOWN, UNAVAILABLE }
    private final Kind kind;
    public DeliveryFailure(Kind kind) { super(kind.name()); this.kind=kind; }
    public Kind kind() { return kind; }
}
