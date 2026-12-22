package com.example.reservations.application.service;
import com.example.reservations.domain.model.*;
import com.example.reservations.application.port.out.*;
import com.example.reservations.domain.exception.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import java.time.*;
import java.util.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@ExtendWith(MockitoExtension.class)
class ReservationServiceTest {
    @Mock ReservationStore store;
    @Mock BookingCatalog catalog;
    @Mock AirportCatalog airports;
    ReservationService service;
    @BeforeEach void setup() { service = new ReservationService(store, catalog, airports, Clock.fixed(NOW, ZoneOffset.UTC)); }
    void references() {
        when(catalog.findUsuario(1L)).thenReturn(Optional.of(usuario()));
        when(catalog.findItinerario(1L)).thenReturn(Optional.of(itinerario()));
        when(catalog.findPasajeros(Set.of(1L))).thenReturn(List.of(pasajero(1)));
    }
    void validAirports() { when(airports.exists(anyString())).thenReturn(true); }
    @Test void createsUsingAuthoritativeCatalogAndReturnsGeneratedId() {
        references(); validAirports();
        when(store.saveWithEvent(any(), eq(-1L), any())).thenReturn(persisted());
        assertThat(service.create(datos(), "key")).isEqualTo(persisted());
        ArgumentCaptor<ReservationEvent> event = ArgumentCaptor.forClass(ReservationEvent.class);
        verify(store).saveWithEvent(eq(nueva("key")), eq(-1L), event.capture());
        assertThat(event.getValue().type()).isEqualTo(ReservationEvent.Type.CREATED);
        assertThat(event.getValue().occurredAt()).isEqualTo(NOW);
        verify(airports).exists("LIM"); verify(airports).exists("CUZ");
    }
    @Test void findHasNoWriteSideEffects() {
        when(store.findById(1L)).thenReturn(Optional.of(persisted()));
        assertThat(service.find(1L)).isEqualTo(persisted());
        verifyNoInteractions(catalog, airports);
        verify(store).findById(1L); verifyNoMoreInteractions(store);
    }
    @Test void modifiesPassengersAndRecordsEvent() {
        when(store.findById(1L)).thenReturn(Optional.of(persisted()));
        when(catalog.findUsuario(1L)).thenReturn(Optional.of(usuario()));
        when(catalog.findItinerario(1L)).thenReturn(Optional.of(itinerario()));
        when(catalog.findPasajeros(Set.of(2L))).thenReturn(List.of(pasajero(2)));
        validAirports();
        Reserva changed = persisted().modificar(usuario(), itinerario(), List.of(pasajero(2)));
        when(store.saveWithEvent(eq(changed), eq(0L), any())).thenReturn(changed);
        assertThat(service.modify(1L, 0, new DatosReserva(1L, 1L, Set.of(2L)))).isEqualTo(changed);
        verify(store).saveWithEvent(eq(changed), eq(0L), argThat(e -> e.type() == ReservationEvent.Type.MODIFIED));
    }
    @Test void identicalModificationDoesNotPublishEvent() {
        references(); validAirports();
        when(store.findById(1L)).thenReturn(Optional.of(persisted()));
        assertThat(service.modify(1L, 0, datos()).version()).isZero();
        verify(store, never()).saveWithEvent(any(), anyLong(), any());
    }
    @Test void cancellationDoesNotDependOnExternalCatalogs() {
        when(store.findById(1L)).thenReturn(Optional.of(persisted()));
        Reserva cancelled = persisted().cancelar();
        when(store.saveWithEvent(eq(cancelled), eq(0L), any())).thenReturn(cancelled);
        assertThat(service.cancel(1L, 0)).isEqualTo(cancelled);
        verifyNoInteractions(catalog, airports);
        verify(store).saveWithEvent(eq(cancelled), eq(0L), argThat(e -> e.type() == ReservationEvent.Type.CANCELLED));
    }
    @Test void cancellationIsIdempotentAndCancelledReservationsCannotChange() {
        when(store.findById(1L)).thenReturn(Optional.of(persisted().cancelar()));
        assertThat(service.cancel(1L, 1).version()).isEqualTo(1);
        assertThatIllegalStateException().isThrownBy(() -> service.modify(1L, 1, datos()));
        verifyNoInteractions(catalog, airports);
        verify(store, never()).saveWithEvent(any(), anyLong(), any());
    }
    @Test void rejectsMissingAndStaleReservations() {
        assertThatThrownBy(() -> service.find(1L)).isInstanceOf(ReservationNotFoundException.class);
        assertThatThrownBy(() -> service.modify(1L, 0, datos())).isInstanceOf(ReservationNotFoundException.class);
        assertThatThrownBy(() -> service.cancel(1L, 0)).isInstanceOf(ReservationNotFoundException.class);
        when(store.findById(1L)).thenReturn(Optional.of(persisted().cancelar()));
        assertThatThrownBy(() -> service.cancel(1L, 0)).isInstanceOf(VersionConflictException.class);
        assertThatThrownBy(() -> service.modify(1L, 0, datos())).isInstanceOf(VersionConflictException.class);
        verify(store, never()).saveWithEvent(any(), anyLong(), any());
    }
    @Test void rejectsMissingMasterReferences() {
        assertThatThrownBy(() -> service.create(datos(), "key")).isInstanceOf(ReferenceNotFoundException.class);
        when(catalog.findUsuario(1L)).thenReturn(Optional.of(usuario()));
        assertThatThrownBy(() -> service.create(datos(), "key")).isInstanceOf(ReferenceNotFoundException.class);
        when(catalog.findItinerario(1L)).thenReturn(Optional.of(itinerario()));
        assertThatThrownBy(() -> service.create(datos(), "key")).isInstanceOf(ReferenceNotFoundException.class);
        verify(store, never()).saveWithEvent(any(), anyLong(), any()); // sólo la consulta previa por clave; nunca se escribe
        verifyNoInteractions(airports);
    }
    @Test void rejectsUnknownAirportsAndProviderFailuresWithoutWriting() {
        references();
        assertThatThrownBy(() -> service.create(datos(), "key")).isInstanceOf(UnknownAirportException.class).hasMessageContaining("LIM");
        when(airports.exists("LIM")).thenReturn(true);
        assertThatThrownBy(() -> service.create(datos(), "key")).isInstanceOf(UnknownAirportException.class).hasMessageContaining("CUZ");
        RuntimeException unavailable = new RuntimeException("Unavailable");
        when(airports.exists("LIM")).thenThrow(unavailable);
        assertThatThrownBy(() -> service.create(datos(), "key")).isSameAs(unavailable);
        verify(store, never()).saveWithEvent(any(), anyLong(), any());
    }
    @Test void validatesAllSegmentsAndDeduplicatesAirportLookups() {
        when(catalog.findUsuario(1L)).thenReturn(Optional.of(usuario()));
        when(catalog.findPasajeros(Set.of(1L))).thenReturn(List.of(pasajero(1)));
        Itinerario multi = new Itinerario(1L, itinerario().precio(), "PEN", List.of(
                new ItinerarioSegmento(segmento(1, "LIM", "CUZ"), 1),
                new ItinerarioSegmento(segmento(2, "CUZ", "AQP"), 2)));
        when(catalog.findItinerario(1L)).thenReturn(Optional.of(multi)); validAirports();
        when(store.saveWithEvent(any(), anyLong(), any())).thenAnswer(call -> call.getArgument(0));
        service.create(datos(), "key");
        verify(airports, times(1)).exists("CUZ"); verify(airports).exists("AQP");
    }
    @Test void rejectsPastAndPresentDepartures() {
        when(catalog.findUsuario(1L)).thenReturn(Optional.of(usuario()));
        when(catalog.findPasajeros(Set.of(1L))).thenReturn(List.of(pasajero(1)));
        for (int offset : new int[]{0, -1}) {
            Segmento past = new Segmento(1L, "LIM", "CUZ", "LATAM", LocalDateTime.ofInstant(NOW.plusSeconds(offset), ZoneOffset.UTC));
            when(catalog.findItinerario(1L)).thenReturn(Optional.of(new Itinerario(1L, itinerario().precio(), "PEN", List.of(new ItinerarioSegmento(past, 1)))));
            assertThatIllegalArgumentException().isThrownBy(() -> service.create(datos(), "key"));
        }
        verify(store, times(2)).findByIdempotencyKey(1L, "key"); // única interacción: la consulta previa por clave
        verifyNoMoreInteractions(store);
        verifyNoInteractions(airports);
    }
    @Test void propagatesConcurrentWriteAndIdempotencyConflicts() {
        when(store.findById(1L)).thenReturn(Optional.of(persisted()));
        when(store.saveWithEvent(any(), eq(0L), any())).thenThrow(new VersionConflictException());
        assertThatThrownBy(() -> service.cancel(1L, 0)).isInstanceOf(VersionConflictException.class);
        references(); validAirports();
        doThrow(new DuplicateReservationException()).when(store).saveWithEvent(any(), eq(-1L), any());
        assertThatThrownBy(() -> service.create(datos(), "key")).isInstanceOf(DuplicateReservationException.class);
    }
    @Test void repeatingTheSameRequestReplaysTheExistingReservationWithoutTouchingCatalogAirportsOrEvents() {
        when(store.findByIdempotencyKey(1L, "key")).thenReturn(Optional.of(persisted()));
        assertThat(service.create(datos(), "key")).isEqualTo(persisted());
        verifyNoInteractions(catalog, airports);
        verify(store, never()).saveWithEvent(any(), anyLong(), any());
    }
    @Test void aReplayStillWorksAfterTheFlightDepartedBecauseNothingIsRevalidated() {
        when(store.findByIdempotencyKey(1L, "key")).thenReturn(Optional.of(persisted()));
        var late = Clock.fixed(NOW.plusSeconds(365L * 24 * 3600 * 100), ZoneOffset.UTC);
        assertThat(new ReservationService(store, catalog, airports, late).create(datos(), "key")).isEqualTo(persisted());
    }
    @Test void theSameKeyWithADifferentRequestIsAConflict() {
        when(store.findByIdempotencyKey(1L, "key")).thenReturn(Optional.of(persisted()));
        // (Otro usuario con la misma clave no es un conflicto: la clave es única por usuario, no global.)
        for (DatosReserva other : List.of(new DatosReserva(1L, 2L, Set.of(1L)), new DatosReserva(1L, 1L, Set.of(1L, 2L)))) {
            assertThatThrownBy(() -> service.create(other, "key")).isInstanceOf(DuplicateReservationException.class);
        }
        verify(store, never()).saveWithEvent(any(), anyLong(), any());
    }
    @Test void losingTheRaceToAnIdenticalRequestReplaysTheWinnerAndALosingDifferentOneConflicts() {
        references(); validAirports();
        when(store.findByIdempotencyKey(1L, "key")).thenReturn(Optional.empty(), Optional.of(persisted()));
        doThrow(new DuplicateReservationException()).when(store).saveWithEvent(any(), eq(-1L), any());
        assertThat(service.create(datos(), "key")).isEqualTo(persisted());

        when(store.findByIdempotencyKey(1L, "other")).thenReturn(Optional.empty(), Optional.of(persisted()));
        when(catalog.findItinerario(2L)).thenReturn(Optional.of(itinerario()));
        assertThatThrownBy(() -> service.create(new DatosReserva(1L, 2L, Set.of(1L)), "other")).isInstanceOf(DuplicateReservationException.class);
    }
    /** Etapa 18, tarea 5: ni la aplicación ni la infraestructura repiten una escritura fallida; la repetición es del cliente, con su clave. */
    @Test void aFailedWriteIsNeverRetriedByTheService() {
        references(); validAirports();
        when(store.saveWithEvent(any(), eq(-1L), any())).thenThrow(new PersistenceException(new RuntimeException("db")));
        assertThatThrownBy(() -> service.create(datos(), "key")).isInstanceOf(PersistenceException.class);
        verify(store, times(1)).saveWithEvent(any(), eq(-1L), any());

        when(store.findById(1L)).thenReturn(Optional.of(persisted()));
        when(store.saveWithEvent(any(), eq(0L), any())).thenThrow(new PersistenceException(new RuntimeException("db")));
        assertThatThrownBy(() -> service.cancel(1L, 0)).isInstanceOf(PersistenceException.class);
        verify(store, times(1)).saveWithEvent(any(), eq(0L), any());
    }
    @Test void validatesArguments() {
        assertThatNullPointerException().isThrownBy(() -> service.find(null));
        assertThatIllegalArgumentException().isThrownBy(() -> service.find(0L));
        assertThatIllegalArgumentException().isThrownBy(() -> service.cancel(1L, -1));
        assertThatIllegalArgumentException().isThrownBy(() -> service.modify(1L, -1, datos()));
        assertThatNullPointerException().isThrownBy(() -> service.create(null, "key"));
    }
}
