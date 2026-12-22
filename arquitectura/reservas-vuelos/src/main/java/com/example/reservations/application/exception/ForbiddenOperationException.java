package com.example.reservations.application.exception;
public final class ForbiddenOperationException extends RuntimeException {
    public ForbiddenOperationException() { super("Operación no permitida"); }
}
