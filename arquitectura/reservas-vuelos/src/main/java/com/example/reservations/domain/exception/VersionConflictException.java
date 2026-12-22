package com.example.reservations.domain.exception;
public class VersionConflictException extends RuntimeException {
    public VersionConflictException() { super("La reserva fue modificada por otra operación"); }
}
