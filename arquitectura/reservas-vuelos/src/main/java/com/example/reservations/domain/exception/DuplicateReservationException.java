package com.example.reservations.domain.exception;
public class DuplicateReservationException extends RuntimeException {
    public DuplicateReservationException() { super("La clave de idempotencia ya pertenece a una reserva"); }
}
