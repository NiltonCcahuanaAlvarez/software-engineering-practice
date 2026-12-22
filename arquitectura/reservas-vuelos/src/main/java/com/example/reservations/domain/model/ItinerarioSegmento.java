package com.example.reservations.domain.model;
import java.util.Objects;
public record ItinerarioSegmento(Segmento segmento, int orden) {
    public ItinerarioSegmento {
        Objects.requireNonNull(segmento, "segmento");
        if (orden <= 0) throw new com.example.reservations.domain.exception.DomainException("Orden debe ser positivo");
    }
}
