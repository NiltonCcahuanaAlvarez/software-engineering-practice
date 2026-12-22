package com.example.reservations.application.service;
import com.example.reservations.application.port.in.*;
import com.example.reservations.application.port.out.ReservationQueryPort;
import com.example.reservations.domain.model.Reserva;
import org.junit.jupiter.api.Test;
import java.util.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ListReservationsServiceTest {
    final ReservationQueryPort port = mock(ReservationQueryPort.class);
    final ListReservationsService service = new ListReservationsService(port);
    Reserva withId(long id) {
        Reserva r = persisted();
        return new Reserva(id, r.usuario(), r.itinerario(), r.pasajeros(), "key-" + id, r.estado(), 0);
    }
    @Test void emptyAndFinalPagesHaveNoCursor() {
        ReservationQuery query = new ReservationQuery(null, null, 20, null);
        when(port.findAfter(null, null, 0, 21)).thenReturn(List.of());
        assertThat(service.list(query)).isEqualTo(new ReservationPage(List.of(), null));
        when(port.findAfter(null, null, 0, 21)).thenReturn(List.of(persisted()));
        assertThat(service.list(query).siguienteCursor()).isNull();
    }
    @Test void fetchesOneExtraAndResumesWithoutOffset() {
        ReservationQuery first = new ReservationQuery(1L, Reserva.Estado.ACTIVA, 1, null);
        when(port.findAfter(1L, Reserva.Estado.ACTIVA, 0, 2)).thenReturn(List.of(withId(1), withId(2)));
        ReservationPage page = service.list(first);
        assertThat(page.items()).extracting(Reserva::id).containsExactly(1L);
        assertThat(page.siguienteCursor()).isNotBlank();
        when(port.findAfter(1L, Reserva.Estado.ACTIVA, 1, 2)).thenReturn(List.of(withId(2)));
        ReservationPage next = service.list(new ReservationQuery(1L, Reserva.Estado.ACTIVA, 1, page.siguienteCursor()));
        assertThat(next.items()).extracting(Reserva::id).containsExactly(2L);
        assertThat(next.siguienteCursor()).isNull();
    }
    @Test void rejectsMalformedAndIncompatibleCursorsBeforeQuerying() {
        var original = new ReservationQuery(1L, Reserva.Estado.ACTIVA, 20, null);
        String cursor = ReservationCursor.encode(10, original);
        for (ReservationQuery query : List.of(
                new ReservationQuery(2L, Reserva.Estado.ACTIVA, 20, cursor),
                new ReservationQuery(1L, Reserva.Estado.CANCELADA, 20, cursor),
                new ReservationQuery(1L, Reserva.Estado.ACTIVA, 10, cursor),
                new ReservationQuery(null, null, 20, "%%%"),
                new ReservationQuery(null, null, 20, "YQ"),
                new ReservationQuery(null, null, 20, ReservationCursor.encode(0, new ReservationQuery(null, null, 20, null))),
                new ReservationQuery(null, null, 20, "djF8YWJjfC18LXwyMA"))) {
            assertThatIllegalArgumentException().isThrownBy(() -> service.list(query));
        }
        verifyNoInteractions(port);
    }
    @Test void boundsAndImmutabilityAreEnforced() {
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationQuery(0L, null, 20, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationQuery(null, null, 0, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationQuery(null, null, 101, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationQuery(null, null, 20, ""));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationQuery(null, null, 20, "a".repeat(2049)));
        List<Reserva> source = new ArrayList<>(List.of(persisted()));
        var page = new ReservationPage(source, null); source.clear();
        assertThat(page.items()).hasSize(1);
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> page.items().clear());
    }
}
