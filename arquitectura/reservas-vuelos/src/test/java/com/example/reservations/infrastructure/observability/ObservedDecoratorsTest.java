package com.example.reservations.infrastructure.observability;
import com.example.reservations.application.messaging.IntegrationEvent;
import com.example.reservations.application.port.out.*;
import com.example.reservations.domain.model.*;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** docs/19-observabilidad.md §4.3: las métricas del outbox, del buzón y de los tramos del plazo, con etiquetas de conjunto cerrado. */
class ObservedDecoratorsTest {
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final Instant now = Instant.parse("2026-11-04T00:10:00Z");

    private DispatchStore.Claim claim(String type, int attempts) {
        return new DispatchStore.Claim(UUID.randomUUID(), "EVENT", "{}", UUID.randomUUID(), attempts, UUID.randomUUID(), type);
    }

    @Test void everyOutcomeOfAnOutboxMessageIsCountedUnderItsTypeAndAnUnknownTypeCannotCreateNewSeries() {
        var store = new ObservedDispatchStore(mock(DispatchStore.class), meters);
        store.published(claim("reservation.created", 1), now);
        store.failed(claim("reservation.created", 2), now, false);
        store.released(claim("reservation.cancelled", 1), now);
        store.failed(claim("reservation.created", 5), now, true);
        store.failed(claim("reservation.created", 1), now, true);
        store.published(claim("tipo-malicioso-" + UUID.randomUUID(), 1), now);
        store.published(claim(null, 1), now);
        assertThat(meters.get("reservations.messaging.published").tags("type", "reservation.created", "outcome", "ok").counter().count()).isEqualTo(1);
        assertThat(meters.get("reservations.messaging.published").tags("type", "reservation.created", "outcome", "transient").counter().count()).isEqualTo(1);
        assertThat(meters.get("reservations.messaging.published").tags("type", "reservation.cancelled", "outcome", "unavailable").counter().count()).isEqualTo(1);
        assertThat(meters.get("reservations.messaging.published").tags("type", "other", "outcome", "ok").counter().count()).as("tipos ajenos al catálogo").isEqualTo(2);
        assertThat(meters.get("reservations.messaging.dead").tag("reason", "ATTEMPTS").counter().count()).isEqualTo(1);
        assertThat(meters.get("reservations.messaging.dead").tag("reason", "PERMANENT").counter().count()).isEqualTo(1);
    }

    @Test void theInboxDecoratorMeasuresTheEndToEndDeliveryLagAndLeavesCountingReceptionToTheStore() {
        var inbox = new ObservedNotificationInbox(mock(NotificationInbox.class), meters);
        var event = new IntegrationEvent(UUID.randomUUID(), "reservation.created", 1, now, UUID.randomUUID(), "reservations",
                new IntegrationEvent.Payload("7", "1", 0, new IntegrationEvent.ItineraryRef("1")));
        inbox.accept(event, now);
        inbox.quarantine(UUID.randomUUID(), "{}", "INVALID_EVENT", now);
        // Auditoría O-06: contar aquí "aceptado" era mentira cuando el almacén ponía el mensaje en cuarentena por dentro.
        assertThat(meters.find("reservations.messaging.consumed").counter()).isNull();

        var work = new NotificationInbox.Work(UUID.randomUUID(), UUID.randomUUID(), "{}", 1, UUID.randomUUID(), "reservation.created", now);
        inbox.completed(work, now.plusSeconds(42));
        var lag = meters.get("reservations.messaging.delivery.latency").tag("type", "reservation.created").timer();
        assertThat(lag.count()).isEqualTo(1);
        assertThat(lag.totalTime(java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(42.0);
        // Sin occurredAt, o con un reloj adelantado, no se inventa un lag.
        inbox.completed(new NotificationInbox.Work(UUID.randomUUID(), UUID.randomUUID(), "{}", 1), now);
        inbox.completed(work, now.minusSeconds(5));
        assertThat(lag.count()).isEqualTo(1);
        inbox.failed(work, now, true, false);
        assertThat(meters.get("reservations.messaging.dead").tag("reason", "INBOX").counter().count()).isEqualTo(1);
    }

    @Test void theStoreCountsOnlyWhatWasActuallyWrittenAndChargesTheStagesOfTheRequest() throws Exception {
        var delegate = mock(ReservationStore.class);
        var saved = com.example.reservations.TestFixtures.persisted();
        var created = new ReservationEvent(UUID.randomUUID(), ReservationEvent.Type.CREATED, saved, now, 1L);
        when(delegate.saveWithEvent(any(), anyLong(), any())).thenReturn(saved);
        when(delegate.findByIdempotencyKey(1L, "k")).thenReturn(Optional.of(saved)).thenReturn(Optional.empty());
        var store = new ObservedReservationStore(delegate, meters);
        try (var scope = RequestBudget.open(Duration.ofSeconds(4), null)) {
            store.findByIdempotencyKey(1L, "k");
            store.findByIdempotencyKey(1L, "k");
            store.saveWithEvent(saved, -1, created);
            var snapshot = RequestBudget.snapshot().orElseThrow();
            assertThat(snapshot.readsNanos()).isPositive();
            assertThat(snapshot.writeNanos()).isPositive();
            assertThat(snapshot.catalogNanos()).isZero();
        }
        assertThat(meters.get("reservations.events.recorded").tag("type", "created").counter().count()).isEqualTo(1);
        assertThat(meters.get("reservations.idempotency.hits").counter().count()).isEqualTo(1);

        // Si la escritura falla no se cuenta ningún evento.
        when(delegate.saveWithEvent(any(), anyLong(), any())).thenThrow(new IllegalStateException("falla"));
        assertThatThrownBy(() -> store.saveWithEvent(saved, -1, created)).isInstanceOf(IllegalStateException.class);
        assertThat(meters.get("reservations.events.recorded").tag("type", "created").counter().count()).isEqualTo(1);
    }

    @Test void outsideARequestTheStageAccountingIsANoOp() {
        var store = new ObservedReservationStore(mock(ReservationStore.class), meters);
        assertThatCode(() -> store.findById(1L)).doesNotThrowAnyException();
        assertThat(RequestBudget.snapshot()).isEmpty();
    }
}
