package com.example.reservations.domain.model;
import java.time.Instant;
import java.util.*;
public record ReservationEvent(UUID eventId, Type type, Reserva reservation, Instant occurredAt, Long actorId) {
    public ReservationEvent(UUID eventId, Type type, Reserva reservation, Instant occurredAt) {
        this(eventId, type, reservation, occurredAt, null);
    }
    public enum Type { CREATED, MODIFIED, CANCELLED }
    public ReservationEvent {
        Objects.requireNonNull(eventId);
        Objects.requireNonNull(type);
        Objects.requireNonNull(reservation);
        Objects.requireNonNull(occurredAt);
    }
    public ReservationEvent withReservation(Reserva persisted) {
        return new ReservationEvent(eventId, type, persisted, occurredAt, actorId);
    }
}
