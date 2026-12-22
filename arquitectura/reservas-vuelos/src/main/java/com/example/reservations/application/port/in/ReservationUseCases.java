package com.example.reservations.application.port.in;
import com.example.reservations.domain.model.*;
public interface ReservationUseCases {
    Reserva create(DatosReserva datos, String idempotencyKey);
    Reserva find(Long id);
    Reserva modify(Long id, long expectedVersion, DatosReserva datos);
    Reserva cancel(Long id, long expectedVersion);
}
