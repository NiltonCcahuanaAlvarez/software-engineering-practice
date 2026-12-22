package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
@Entity @Table(name = "itinerario_segmento",
        uniqueConstraints = @UniqueConstraint(name = "uq_itinerario_orden", columnNames = {"itinerario_id", "orden"}))
public class ItinerarioSegmentoJpa {
    @EmbeddedId ItinerarioSegmentoId id;
    @MapsId("itinerarioId") @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "itinerario_id", nullable = false) ItinerarioJpa itinerario;
    @MapsId("segmentoId") @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "segmento_id", nullable = false) SegmentoJpa segmento;
    @Column(nullable = false) int orden;
    protected ItinerarioSegmentoJpa() {}
    public SegmentoJpa getSegmento() { return segmento; }
    public int getOrden() { return orden; }
}
