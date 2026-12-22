package com.example.reservations.application.messaging;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.example.reservations.application.port.out.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * docs/19-observabilidad.md §1.4: el despachador, el consumidor y el trabajador declaran, por mensaje, a qué correlación
 * pertenece su trabajo (la de la petición que lo originó) y dejan los hechos de §3.1; application no conoce el MDC.
 */
class MessagingLogContextTest {
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-04T00:00:00Z"), ZoneOffset.UTC);
    private final RetryPolicy retry = new RetryPolicy(() -> 0.5);
    private final ch.qos.logback.classic.Logger dispatcherLog = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(OutboxDispatcherService.class);
    private final ch.qos.logback.classic.Logger workerLog = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(NotificationWorker.class);
    private final ch.qos.logback.classic.Logger consumerLog = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(NotificationConsumerService.class);
    private final ListAppender<ILoggingEvent> lines = new ListAppender<>();
    /** Contexto de prueba: recuerda qué correlación está abierta y cuáles se abrieron y cerraron. */
    private final AtomicReference<UUID> open = new AtomicReference<>();
    private final List<UUID> opened = new ArrayList<>();
    private final LogContext context = id -> { opened.add(id); UUID previous = open.getAndSet(id); return () -> open.set(previous); };

    @BeforeEach void attach() {
        lines.start();
        for (var l : List.of(dispatcherLog, workerLog, consumerLog)) { l.addAppender(lines); l.setLevel(ch.qos.logback.classic.Level.DEBUG); }
    }
    @AfterEach void detach() { for (var l : List.of(dispatcherLog, workerLog, consumerLog)) l.detachAppender(lines); }

    private static Map<String, Object> fields(ILoggingEvent e) {
        var m = new LinkedHashMap<String, Object>(); e.getKeyValuePairs().forEach(kv -> m.put(kv.key, kv.value)); return m;
    }
    private IntegrationEvent event(UUID correlation) {
        return new IntegrationEvent(UUID.randomUUID(), "reservation.created", 1, clock.instant(), correlation, "reservations",
                new IntegrationEvent.Payload("7", "1", 0, new IntegrationEvent.ItineraryRef("1")));
    }

    @Test void thePublicationRunsInsideTheCorrelationOfTheRequestThatOriginatedTheMessage() {
        var store = mock(DispatchStore.class); var correlation = UUID.randomUUID();
        var claim = new DispatchStore.Claim(UUID.randomUUID(), "EVENT", "p", UUID.randomUUID(), 1, correlation, "reservation.created");
        when(store.claim(any(), any())).thenReturn(Optional.of(claim), Optional.empty());
        var during = new AtomicReference<UUID>();
        new OutboxDispatcherService(store, (payload, dead) -> during.set(open.get()), clock, retry, context).dispatch(5);
        assertThat(during.get()).isEqualTo(correlation);
        assertThat(open.get()).as("el ámbito se cierra al terminar el mensaje").isNull();
        assertThat(lines.list).hasSize(1);
        assertThat(lines.list.getFirst().getLevel()).as("publicar con éxito es DEBUG: lo cuenta la métrica").isEqualTo(ch.qos.logback.classic.Level.DEBUG);
        assertThat(fields(lines.list.getFirst())).containsEntry("event", "messaging.publish").containsEntry("messageType", "reservation.created");
    }

    @Test void aMessageThatExhaustsItsAttemptsGoesToDeadLetterWithAnErrorRecordThatCarriesNoPayload() {
        var store = mock(DispatchStore.class); var correlation = UUID.randomUUID();
        var claim = new DispatchStore.Claim(UUID.randomUUID(), "EVENT", "{\"secreto\":\"no-debe-salir\"}", UUID.randomUUID(), 5, correlation, "reservation.created");
        when(store.claim(any(), any())).thenReturn(Optional.of(claim), Optional.empty());
        new OutboxDispatcherService(store, (payload, dead) -> { throw new DeliveryFailure(DeliveryFailure.Kind.TRANSIENT); }, clock, retry, context).dispatch(5);
        var dead = lines.list.stream().filter(e -> "messaging.dead".equals(fields(e).get("event"))).toList();
        assertThat(dead).hasSize(1);
        assertThat(dead.getFirst().getLevel()).isEqualTo(ch.qos.logback.classic.Level.ERROR);
        assertThat(fields(dead.getFirst())).containsEntry("reason", "ATTEMPTS").containsEntry("attempt", 5);
        assertThat(fields(dead.getFirst()).values().toString() + dead.getFirst().getFormattedMessage()).doesNotContain("no-debe-salir");
        assertThat(opened).containsExactly(correlation);
    }

    @Test void aTransientFailureIsAWarningAndAnUnavailableDestinationPausesTheBatchWithoutAnError() {
        var store = mock(DispatchStore.class);
        var first = new DispatchStore.Claim(UUID.randomUUID(), "EVENT", "a", UUID.randomUUID(), 1, UUID.randomUUID(), "reservation.created");
        when(store.claim(any(), any())).thenReturn(Optional.of(first));
        new OutboxDispatcherService(store, (payload, dead) -> { throw new DeliveryFailure(DeliveryFailure.Kind.UNAVAILABLE); }, clock, retry, context).dispatch(5);
        assertThat(lines.list).hasSize(1);
        assertThat(lines.list.getFirst().getLevel()).isEqualTo(ch.qos.logback.classic.Level.WARN);
        assertThat(fields(lines.list.getFirst())).containsEntry("outcome", "unavailable");
        verify(store, times(1)).claim(any(), any());
    }

    @Test void theConsumerReceivesInsideTheCorrelationOfTheEventAndLeavesTheOutcomeToTheStore() {
        var inbox = mock(NotificationInbox.class); var codec = mock(EventCodec.class); var correlation = UUID.randomUUID();
        var event = event(correlation);
        when(codec.decode(any())).thenReturn(event);
        var during = new AtomicReference<UUID>();
        doAnswer(call -> { during.set(open.get()); return null; }).when(inbox).accept(any(), any());
        new NotificationConsumerService(inbox, codec, clock, context).receive(new byte[]{1});
        assertThat(during.get()).isEqualTo(correlation);
        // Auditoría O-06: el resultado (aceptado, reemplazado, duplicado, en cuarentena) lo decide, registra y cuenta JdbcNotificationInbox;
        // si el servicio escribiera "recibido" aquí, lo haría también para un mensaje que el almacén puso en cuarentena.
        assertThat(lines.list).isEmpty();
    }

    @Test void anUndecodableMessageIsHandedToTheStoreToQuarantineWithoutItsBytesBeingLogged() {
        var inbox = mock(NotificationInbox.class); var codec = mock(EventCodec.class);
        when(codec.decode(any())).thenThrow(new IllegalArgumentException("malformado"));
        when(codec.tombstone(any())).thenReturn("{}");
        new NotificationConsumerService(inbox, codec, clock, context).receive("datos-privados".getBytes());
        verify(inbox).quarantine(any(), any(), eq("INVALID_EVENT"), any());
        assertThat(lines.list.stream().map(ILoggingEvent::getFormattedMessage).toList()).noneMatch(m -> m.contains("datos-privados"));
    }

    @Test void theWorkerDeliversInsideTheCorrelationAndAnExhaustedMessageIsAnErrorForAPerson() {
        var inbox = mock(NotificationInbox.class); var effect = mock(NotificationEffect.class); var codec = mock(EventCodec.class);
        var correlation = UUID.randomUUID();
        var ok = new NotificationInbox.Work(UUID.randomUUID(), UUID.randomUUID(), "{}", 1, correlation, "reservation.created", clock.instant());
        var last = new NotificationInbox.Work(UUID.randomUUID(), UUID.randomUUID(), "{}", 5, UUID.randomUUID(), "reservation.created", clock.instant());
        when(inbox.claim(any(), any())).thenReturn(Optional.of(ok), Optional.of(last), Optional.empty());
        when(inbox.current(any())).thenReturn(true);
        when(codec.decode(any())).thenReturn(event(correlation));
        var during = new AtomicReference<UUID>();
        doAnswer(call -> { during.set(open.get()); return null; }).doThrow(new DeliveryFailure(DeliveryFailure.Kind.TRANSIENT)).when(effect).deliver(any());
        new NotificationWorker(inbox, effect, codec, clock, retry, context).dispatch(5);
        assertThat(during.get()).isEqualTo(correlation);
        var errors = lines.list.stream().filter(e -> e.getLevel() == ch.qos.logback.classic.Level.ERROR).toList();
        assertThat(errors).hasSize(1);
        assertThat(fields(errors.getFirst())).containsEntry("event", "messaging.dead").containsEntry("attempt", 5);
    }

    @Test void withoutAContextTheServicesStillWork() {
        var store = mock(DispatchStore.class);
        when(store.claim(any(), any())).thenReturn(Optional.of(new DispatchStore.Claim(UUID.randomUUID(), "EVENT", "p", UUID.randomUUID(), 1)), Optional.empty());
        assertThatCode(() -> new OutboxDispatcherService(store, (payload, dead) -> { }, clock, retry).dispatch(5)).doesNotThrowAnyException();
    }
}
