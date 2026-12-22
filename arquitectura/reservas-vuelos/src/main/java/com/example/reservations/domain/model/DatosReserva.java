package com.example.reservations.domain.model;
import java.util.*;
/** Comando de aplicación; no es un DTO de exposición REST. */
public record DatosReserva(Long usuarioId, Long itinerarioId, Set<Long> pasajeroIds) {
    public DatosReserva {
        Reglas.id(usuarioId);
        Reglas.id(itinerarioId);
        pasajeroIds = Set.copyOf(Objects.requireNonNull(pasajeroIds, "pasajeroIds"));
        if (pasajeroIds.isEmpty()) throw new com.example.reservations.domain.exception.DomainException("Reserva sin pasajeros");
        pasajeroIds.forEach(Reglas::id);
    }
}
