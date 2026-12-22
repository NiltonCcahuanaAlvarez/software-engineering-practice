package com.example.reservations.domain.model;
import java.time.LocalDateTime;
import java.util.Objects;
/** fecha representa UTC sin zona para respetar TIMESTAMP del DDL adjunto. */
public record Segmento(Long id, String origen, String destino, String aerolinea, LocalDateTime fecha) {
    public Segmento {
        Reglas.id(id);
        Reglas.texto(origen, 10);
        Reglas.texto(destino, 10);
        Reglas.texto(aerolinea, 100);
        Objects.requireNonNull(fecha, "fecha");
        if (origen.equals(destino)) throw new com.example.reservations.domain.exception.DomainException("Origen y destino deben ser distintos");
    }
}
