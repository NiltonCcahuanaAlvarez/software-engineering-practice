package com.example.reservations.application.port.out;
import java.time.*;
import java.util.*;
public interface DispatchStore {
    /** {@code correlationId} y {@code type} salen del propio mensaje (pueden ser null en mensajes sin ellos, p. ej. los muertos). */
    record Claim(UUID id, String destination, String payload, UUID token, int attempts, UUID correlationId, String type) {
        public Claim(UUID id, String destination, String payload, UUID token, int attempts) { this(id, destination, payload, token, attempts, null, null); }
    }
    Optional<Claim> claim(Instant now, Duration lease);
    void published(Claim claim, Instant now);
    void failed(Claim claim, Instant nextAttempt, boolean terminal);
    /** Devuelve el mensaje a la cola sin contar el intento: el fallo fue del destino, no del mensaje. */
    void released(Claim claim, Instant nextAttempt);
}
