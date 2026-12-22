package com.example.reservations.domain.exception;
public class ReservationNotFoundException extends RuntimeException {
    public ReservationNotFoundException(Long id) { super("Reserva no encontrada: " + id); }
}
