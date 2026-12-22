package com.example.reservations.domain.model;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
public record Itinerario(Long id, BigDecimal precio, String moneda, List<ItinerarioSegmento> segmentos) {
    public Itinerario {
        Reglas.id(id);
        precio = Objects.requireNonNull(precio, "precio").setScale(2, RoundingMode.UNNECESSARY);
        if (precio.signum() < 0 || precio.precision() > 12) throw new com.example.reservations.domain.exception.DomainException("Precio fuera de NUMERIC(12,2)");
        if (!Objects.requireNonNull(moneda, "moneda").matches("[A-Z]{3}"))
            throw new com.example.reservations.domain.exception.DomainException("Moneda debe tener tres letras mayúsculas");
        segmentos = List.copyOf(Objects.requireNonNull(segmentos, "segmentos")).stream()
                .sorted(Comparator.comparingInt(ItinerarioSegmento::orden)).toList();
        if (segmentos.isEmpty()) throw new com.example.reservations.domain.exception.DomainException("Itinerario sin segmentos");
        Set<Long> ids = new HashSet<>();
        Set<Integer> ordenes = new HashSet<>();
        for (ItinerarioSegmento tramo : segmentos) {
            if (!ids.add(tramo.segmento().id()) || !ordenes.add(tramo.orden()))
                throw new com.example.reservations.domain.exception.DomainException("Segmento u orden duplicado");
        }
    }
}
