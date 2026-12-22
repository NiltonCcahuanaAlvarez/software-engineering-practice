package com.example.reservations.domain.exception;
public class PersistenceException extends RuntimeException {
    public PersistenceException(Throwable cause) { super("No se pudo completar la operación de persistencia", cause); }
}
