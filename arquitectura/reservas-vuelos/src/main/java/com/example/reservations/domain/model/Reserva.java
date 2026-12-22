package com.example.reservations.domain.model;
import java.util.*;
public record Reserva(Long id, Usuario usuario, Itinerario itinerario, List<Pasajero> pasajeros,
                      String idempotencyKey, Estado estado, long version) {
    public enum Estado { ACTIVA, CANCELADA }
    public Reserva {
        if (id != null) Reglas.id(id);
        Objects.requireNonNull(usuario, "usuario");
        Objects.requireNonNull(itinerario, "itinerario");
        pasajeros = List.copyOf(Objects.requireNonNull(pasajeros, "pasajeros")).stream()
                .sorted(Comparator.comparing(Pasajero::id)).toList();
        if (pasajeros.isEmpty() || pasajeros.stream().map(Pasajero::id).distinct().count() != pasajeros.size())
            throw new com.example.reservations.domain.exception.DomainException("Pasajeros vacíos o duplicados");
        Reglas.texto(idempotencyKey, 100);
        Objects.requireNonNull(estado, "estado");
        if (version < 0 || (id == null && (version != 0 || estado != Estado.ACTIVA)))
            throw new com.example.reservations.domain.exception.DomainException("Estado o versión inválidos");
    }
    public static Reserva crear(Usuario usuario, Itinerario itinerario, List<Pasajero> pasajeros, String key) {
        return new Reserva(null, usuario, itinerario, pasajeros, key, Estado.ACTIVA, 0);
    }
    public Reserva modificar(Usuario usuario, Itinerario itinerario, List<Pasajero> pasajeros) {
        if (!this.usuario.id().equals(usuario.id())) throw new com.example.reservations.domain.exception.DomainException("Propietario inmutable");
        if (estado == Estado.CANCELADA) throw new com.example.reservations.domain.exception.ReservationNotModifiableException();
        Reserva datos = new Reserva(id, usuario, itinerario, pasajeros, idempotencyKey, estado, version);
        if (equals(datos)) return this;
        return new Reserva(id, usuario, itinerario, pasajeros, idempotencyKey, estado, Math.incrementExact(version));
    }
    public Reserva cancelar() {
        if (estado == Estado.CANCELADA) return this;
        return new Reserva(id, usuario, itinerario, pasajeros, idempotencyKey, Estado.CANCELADA, Math.incrementExact(version));
    }
    public void requireOwner(long userId) {
        if (usuario.id() != userId) throw new com.example.reservations.domain.exception.ReservationNotFoundException(id);
    }
}
