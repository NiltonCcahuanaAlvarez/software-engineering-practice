package com.example.reservations.application.port.out;
import com.example.reservations.domain.model.Reserva;
import java.util.List;
public interface ReservationQueryPort {
    /** Orden ascendente por identificador, sin offset ni tipos Spring Data en el puerto. */
    List<Reserva> findAfter(Long usuarioId, Reserva.Estado estado, long afterId, int maxResults);
}
