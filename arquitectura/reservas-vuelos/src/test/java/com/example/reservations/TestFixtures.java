package com.example.reservations;
import com.example.reservations.domain.model.*;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
public final class TestFixtures {
    private TestFixtures() {}
    public static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");
    public static Usuario usuario() { return new Usuario(1L); }
    public static Pasajero pasajero(long id) { return new Pasajero(id, "Ana", "Pérez", LocalDate.of(1990, 1, 1)); }
    public static Segmento segmento(long id, String origin, String destination) {
        return new Segmento(id, origin, destination, "LATAM", LocalDateTime.of(2031, 1, 1, 10, 0));
    }
    public static Itinerario itinerario() {
        return new Itinerario(1L, new BigDecimal("100.00"), "PEN",
                List.of(new ItinerarioSegmento(segmento(1, "LIM", "CUZ"), 1)));
    }
    public static DatosReserva datos() { return new DatosReserva(1L, 1L, Set.of(1L)); }
    public static Reserva nueva(String key) { return Reserva.crear(usuario(), itinerario(), List.of(pasajero(1)), key); }
    public static Reserva persisted() {
        return new Reserva(1L, usuario(), itinerario(), List.of(pasajero(1)), "key", Reserva.Estado.ACTIVA, 0);
    }
    public static ReservationEvent event(Reserva r, ReservationEvent.Type type) {
        return new ReservationEvent(UUID.randomUUID(), type, r, NOW);
    }
}
