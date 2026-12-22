package com.example.reservations.application.messaging;
import java.time.Instant;
import java.util.*;
/** Contrato de integración independiente del agregado y de AMQP. */
public record IntegrationEvent(UUID messageId, String type, int schemaVersion, Instant occurredAt,
        UUID correlationId, String source, Payload payload) {
    public record Payload(String reservationId, String userId, long reservationVersion, ItineraryRef itineraryRef) {}
    public record ItineraryRef(String id) {}
    public IntegrationEvent {
        Objects.requireNonNull(messageId); Objects.requireNonNull(correlationId); Objects.requireNonNull(occurredAt);
        if (!"reservations".equals(source) || !Set.of("reservation.created","reservation.modified","reservation.cancelled","reservation.confirmed").contains(type)
                || (schemaVersion != 1 && schemaVersion != 2) || payload == null || payload.itineraryRef() == null
                || !id(payload.reservationId()) || !id(payload.userId()) || !id(payload.itineraryRef().id())
                || payload.reservationVersion()<0 || payload.reservationVersion()>9007199254740991L)
            throw new IllegalArgumentException("INVALID_EVENT");
    }
    private static boolean id(String s) { return s != null && s.matches("[1-9][0-9]{0,18}"); }
    /** Identidad semántica: no incluye representación/version de esquema ni correlación. */
    public String semanticKey() {
        return source+"|"+type+"|"+occurredAt+"|"+payload.reservationId()+"|"+payload.userId()+"|"+payload.reservationVersion()+"|"+payload.itineraryRef().id();
    }
}
