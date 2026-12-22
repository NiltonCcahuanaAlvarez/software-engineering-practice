package com.example.reservations.application.exception;

/** Fallo técnico del catálogo; nunca equivale a una ciudad inexistente. Sin tipos HTTP del framework. */
public final class ExternalCatalogException extends RuntimeException {
    /**
     * CIRCUIT_OPEN: el circuito del catálogo rechazó la llamada sin ejecutarla.
     * DEADLINE: el plazo de la petición no dejó presupuesto para intentar (o recortó el intento).
     */
    public enum Kind { CLIENT_ERROR, SERVER_ERROR, TRANSPORT, INVALID_RESPONSE, SATURATED, CIRCUIT_OPEN, DEADLINE }
    private final Kind kind;
    private final Integer upstreamStatus;

    public ExternalCatalogException(Kind kind, Integer upstreamStatus) {
        super("No se pudo verificar el catálogo externo: " + kind);
        this.kind = java.util.Objects.requireNonNull(kind);
        this.upstreamStatus = upstreamStatus;
    }
    public Kind kind() { return kind; }
    public Integer upstreamStatus() { return upstreamStatus; }
    public boolean permitsCacheFallback() {
        return kind == Kind.SERVER_ERROR || kind == Kind.TRANSPORT || kind == Kind.SATURATED
                || kind == Kind.CIRCUIT_OPEN || kind == Kind.DEADLINE;
    }
}
