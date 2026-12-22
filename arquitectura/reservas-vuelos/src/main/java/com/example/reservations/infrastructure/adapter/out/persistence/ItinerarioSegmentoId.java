package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
import java.io.Serializable;
import java.util.Objects;
@Embeddable
public class ItinerarioSegmentoId implements Serializable {
    @Column(name = "itinerario_id") Long itinerarioId;
    @Column(name = "segmento_id") Long segmentoId;
    protected ItinerarioSegmentoId() {}
    public ItinerarioSegmentoId(Long itinerarioId, Long segmentoId) {
        this.itinerarioId = itinerarioId;
        this.segmentoId = segmentoId;
    }
    @Override public boolean equals(Object other) {
        return this == other || other instanceof ItinerarioSegmentoId id
                && Objects.equals(itinerarioId, id.itinerarioId) && Objects.equals(segmentoId, id.segmentoId);
    }
    @Override public int hashCode() { return Objects.hash(itinerarioId, segmentoId); }
}
