package com.example.reservations.domain.exception;
public class UnknownAirportException extends RuntimeException {
    public UnknownAirportException(String code) { super("Aeropuerto inexistente: " + code); }
}
