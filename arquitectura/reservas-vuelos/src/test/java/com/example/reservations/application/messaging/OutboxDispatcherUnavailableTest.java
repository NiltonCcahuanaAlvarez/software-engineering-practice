package com.example.reservations.application.messaging;
import com.example.reservations.application.port.out.DispatchStore;
import com.example.reservations.application.port.out.EventPublicationPort;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OutboxDispatcherUnavailableTest {
    private final Instant now = Instant.parse("2026-11-07T00:00:00Z");
    private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
    private final DispatchStore store = mock(DispatchStore.class);
    private final EventPublicationPort publisher = mock(EventPublicationPort.class);
    private final OutboxDispatcherService dispatcher = new OutboxDispatcherService(store, publisher, clock, new RetryPolicy(() -> 0.5));
    private DispatchStore.Claim claim(int attempts) { return new DispatchStore.Claim(UUID.randomUUID(), "EVENT", "p", UUID.randomUUID(), attempts); }

    @Test void anUnavailableBrokerReleasesTheMessageWithoutSpendingAnAttemptAndStopsTheBatch() {
        var first = claim(1);
        when(store.claim(any(), any())).thenReturn(Optional.of(first), Optional.of(claim(1)));
        doThrow(new DeliveryFailure(DeliveryFailure.Kind.UNAVAILABLE)).when(publisher).publish(anyString(), anyBoolean());

        dispatcher.dispatch(50);

        verify(store).released(first, now.plus(OutboxDispatcherService.UNAVAILABLE_PAUSE));
        verify(store, never()).failed(any(), any(), anyBoolean());
        verify(store, never()).published(any(), any());
        verify(store, times(1)).claim(any(), any()); // el resto del lote ni se reclama: no se gastan intentos ni se retiene el hilo
    }

    @Test void aLastAttemptMessageIsNotKilledByABrokerOutage() {
        var fifth = claim(5); // con el flujo anterior este mensaje habría pasado a "muerto"
        when(store.claim(any(), any())).thenReturn(Optional.of(fifth));
        doThrow(new DeliveryFailure(DeliveryFailure.Kind.UNAVAILABLE)).when(publisher).publish(anyString(), anyBoolean());

        dispatcher.dispatch(10);

        verify(store).released(eq(fifth), any());
        verify(store, never()).failed(any(), any(), anyBoolean());
    }

    @Test void aGenuineTransientFailureStillConsumesTheAttempt() {
        var one = claim(2);
        when(store.claim(any(), any())).thenReturn(Optional.of(one), Optional.empty());
        doThrow(new DeliveryFailure(DeliveryFailure.Kind.TRANSIENT)).when(publisher).publish(anyString(), anyBoolean());

        dispatcher.dispatch(10);

        verify(store).failed(eq(one), any(), eq(false));
        verify(store, never()).released(any(), any());
    }

    /** H11: la pausa tras UNAVAILABLE ya no es fija: varía ±20 % para que las instancias no reanuden a la vez. */
    @Test void thePauseAfterAnUnavailableBrokerIsJitteredWithinTwentyPercent() {
        for (var expected : java.util.Map.of(0.0, 24, 0.5, 30, 1.0, 36).entrySet()) {
            var jittered = new OutboxDispatcherService(store, publisher, clock, new RetryPolicy(expected::getKey));
            var claim = claim(1);
            when(store.claim(any(), any())).thenReturn(Optional.of(claim));
            doThrow(new DeliveryFailure(DeliveryFailure.Kind.UNAVAILABLE)).when(publisher).publish(anyString(), anyBoolean());
            jittered.dispatch(1);
            verify(store).released(claim, now.plusSeconds(expected.getValue()));
        }
    }
}
