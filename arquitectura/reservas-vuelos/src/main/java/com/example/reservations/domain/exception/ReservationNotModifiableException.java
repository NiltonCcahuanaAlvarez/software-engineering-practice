package com.example.reservations.domain.exception;
public class ReservationNotModifiableException extends IllegalStateException {
    public ReservationNotModifiableException() { super("Reserva cancelada"); }
}
