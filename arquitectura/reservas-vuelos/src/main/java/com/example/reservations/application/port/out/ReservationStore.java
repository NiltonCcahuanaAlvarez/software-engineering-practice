package com.example.reservations.application.port.out;
import com.example.reservations.domain.model.*;
import java.util.Optional;
public interface ReservationStore {
    Optional<Reserva> findById(Long id);
    /**
     * Reserva creada por ese usuario con esa clave de idempotencia (única por usuario). Permite reproducir la respuesta
     * de una creación ya confirmada cuando el cliente la repite tras perder la respuesta original.
     */
    Optional<Reserva> findByIdempotencyKey(Long usuarioId, String idempotencyKey);
    /**
     * Transacción atómica reserva + outbox. expectedVersion=-1 inserta, el resto compara versión.
     * Devuelve ID generado y versión persistida. Claves repetidas producen DuplicateReservationException (el servicio decide si es una repetición legítima).
     * Nunca realiza llamadas al notificador.
     */
    Reserva saveWithEvent(Reserva reservation, long expectedVersion, ReservationEvent event);
}
