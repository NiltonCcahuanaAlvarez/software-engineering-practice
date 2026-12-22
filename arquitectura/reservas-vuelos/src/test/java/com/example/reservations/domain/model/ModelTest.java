package com.example.reservations.domain.model;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;

class ModelTest {
    @Test void validatesIdentifiersTextAndRequiredFields() {
        assertThatNullPointerException().isThrownBy(() -> new Usuario(null));
        assertThatIllegalArgumentException().isThrownBy(() -> new Usuario(0L));
        assertThatIllegalArgumentException().isThrownBy(() -> new Pasajero(1L, " ", "Pérez", LocalDate.now()));
        assertThatIllegalArgumentException().isThrownBy(() -> new Pasajero(1L, "a".repeat(101), "Pérez", LocalDate.now()));
        assertThatNullPointerException().isThrownBy(() -> new Pasajero(1L, null, "Pérez", LocalDate.now()));
        assertThatNullPointerException().isThrownBy(() -> new Pasajero(1L, "Ana", "Pérez", null));
        assertThatIllegalArgumentException().isThrownBy(() -> segmento(1, "LIM", "LIM"));
        assertThatIllegalArgumentException().isThrownBy(() -> segmento(1, "x".repeat(11), "LIM"));
        assertThatNullPointerException().isThrownBy(() -> new Segmento(1L, "LIM", "CUZ", "LATAM", null));
    }
    @ParameterizedTest @ValueSource(strings = {"-0.01", "10000000000", "1.001"})
    void rejectsInvalidPrices(String price) {
        assertThatThrownBy(() -> new Itinerario(1L, new BigDecimal(price), "PEN", itinerario().segmentos()))
                .isInstanceOf(RuntimeException.class);
    }
    @ParameterizedTest @NullSource @ValueSource(strings = {"", "pen", "PE", "PENX", "P3N"})
    void rejectsInvalidCurrency(String currency) {
        assertThatThrownBy(() -> new Itinerario(1L, BigDecimal.ZERO, currency, itinerario().segmentos()))
                .isInstanceOf(RuntimeException.class);
    }
    @Test void preservesOrderWithoutRequiringContiguousPositions() {
        List<ItinerarioSegmento> source = new ArrayList<>(List.of(
                new ItinerarioSegmento(segmento(2, "CUZ", "AQP"), 5),
                new ItinerarioSegmento(segmento(1, "LIM", "CUZ"), 1)));
        Itinerario route = new Itinerario(1L, BigDecimal.ZERO, "USD", source);
        source.clear();
        assertThat(route.segmentos()).extracting(ItinerarioSegmento::orden).containsExactly(1, 5);
        assertThat(route.precio()).isEqualByComparingTo("0");
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> route.segmentos().clear());
    }
    @Test void rejectsInvalidItineraryLinks() {
        assertThatIllegalArgumentException().isThrownBy(() -> new ItinerarioSegmento(segmento(1, "LIM", "CUZ"), 0));
        assertThatNullPointerException().isThrownBy(() -> new ItinerarioSegmento(null, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new Itinerario(1L, BigDecimal.ONE, "PEN", List.of()));
        for (List<ItinerarioSegmento> links : List.of(
                List.of(new ItinerarioSegmento(segmento(1, "LIM", "CUZ"), 1), new ItinerarioSegmento(segmento(1, "LIM", "CUZ"), 2)),
                List.of(new ItinerarioSegmento(segmento(1, "LIM", "CUZ"), 1), new ItinerarioSegmento(segmento(2, "CUZ", "AQP"), 1)))) {
            assertThatIllegalArgumentException().isThrownBy(() -> new Itinerario(1L, BigDecimal.ONE, "PEN", links));
        }
    }
    @Test void validatesReservationPassengersAndIdempotency() {
        assertThatIllegalArgumentException().isThrownBy(() -> Reserva.crear(usuario(), itinerario(), List.of(), "key"));
        assertThatIllegalArgumentException().isThrownBy(() -> Reserva.crear(usuario(), itinerario(), List.of(pasajero(1), pasajero(1)), "key"));
        assertThatIllegalArgumentException().isThrownBy(() -> nueva(" "));
        assertThatIllegalArgumentException().isThrownBy(() -> nueva("x".repeat(101)));
        assertThatIllegalArgumentException().isThrownBy(() -> new DatosReserva(1L, 1L, Set.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new DatosReserva(1L, 1L, Set.of(-1L)));
        assertThatIllegalArgumentException().isThrownBy(() -> new Reserva(null, usuario(), itinerario(), List.of(pasajero(1)), "key", Reserva.Estado.ACTIVA, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new Reserva(1L, usuario(), itinerario(), List.of(pasajero(1)), "key", Reserva.Estado.ACTIVA, -1));
        assertThatIllegalArgumentException().isThrownBy(() -> new Reserva(null, usuario(), itinerario(), List.of(pasajero(1)), "key", Reserva.Estado.CANCELADA, 0));
    }
    @Test void transitionsAreImmutableAndNoOpsDoNotIncrementVersion() {
        Reserva initial = persisted();
        assertThat(initial.modificar(usuario(), itinerario(), List.of(pasajero(1)))).isSameAs(initial);
        Reserva modified = initial.modificar(usuario(), itinerario(), List.of(pasajero(2), pasajero(1)));
        assertThat(initial.version()).isZero();
        assertThat(modified.version()).isEqualTo(1);
        assertThat(modified.pasajeros()).extracting(Pasajero::id).containsExactly(1L, 2L);
        Reserva cancelled = modified.cancelar();
        assertThat(cancelled.version()).isEqualTo(2);
        assertThat(cancelled.estado()).isEqualTo(Reserva.Estado.CANCELADA);
        assertThat(cancelled.cancelar()).isSameAs(cancelled);
        assertThatIllegalStateException().isThrownBy(() -> cancelled.modificar(usuario(), itinerario(), List.of(pasajero(1))));
        Reserva max = new Reserva(1L, usuario(), itinerario(), List.of(pasajero(1)), "key", Reserva.Estado.ACTIVA, Long.MAX_VALUE);
        assertThatExceptionOfType(ArithmeticException.class).isThrownBy(max::cancelar);
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> initial.pasajeros().clear());
    }
    @Test void eventKeepsIdentityAndTimeWhenDatabaseAssignsId() {
        ReservationEvent event = event(nueva("key"), ReservationEvent.Type.CREATED);
        ReservationEvent persisted = event.withReservation(persisted());
        assertThat(persisted.eventId()).isEqualTo(event.eventId());
        assertThat(persisted.occurredAt()).isEqualTo(NOW);
        assertThat(persisted.reservation().id()).isEqualTo(1L);
        assertThatNullPointerException().isThrownBy(() -> new ReservationEvent(null, event.type(), event.reservation(), NOW));
        assertThatNullPointerException().isThrownBy(() -> new ReservationEvent(event.eventId(), null, event.reservation(), NOW));
        assertThatNullPointerException().isThrownBy(() -> new ReservationEvent(event.eventId(), event.type(), null, NOW));
        assertThatNullPointerException().isThrownBy(() -> new ReservationEvent(event.eventId(), event.type(), event.reservation(), null));
    }
}
