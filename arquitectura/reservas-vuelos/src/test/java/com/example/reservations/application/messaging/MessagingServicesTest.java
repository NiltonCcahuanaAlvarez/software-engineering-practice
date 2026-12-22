package com.example.reservations.application.messaging;
import com.example.reservations.application.port.out.*;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
class MessagingServicesTest {
    final Clock clock=Clock.fixed(Instant.parse("2026-11-04T00:00:00Z"),ZoneOffset.UTC);
    final RetryPolicy retry=new RetryPolicy(()->0.5);
    @Test void publicationRetriesAreBoundedAndOneFailureDoesNotStopBatch(){
        var store=mock(DispatchStore.class);var publisher=mock(EventPublicationPort.class);
        var a=new DispatchStore.Claim(UUID.randomUUID(),"EVENT","a",UUID.randomUUID(),5);
        var b=new DispatchStore.Claim(UUID.randomUUID(),"EVENT","b",UUID.randomUUID(),1);
        when(store.claim(any(),any())).thenReturn(Optional.of(a),Optional.of(b),Optional.empty());
        doThrow(new DeliveryFailure(DeliveryFailure.Kind.TRANSIENT)).when(publisher).publish("a",false);
        new OutboxDispatcherService(store,publisher,clock,retry).dispatch(50);
        verify(store).failed(eq(a),eq(clock.instant().plusSeconds(480)),eq(true));
        verify(store).published(b,clock.instant());
    }
    @Test void permanentErrorsGoDirectlyToDeadLetterIntent(){
        var store=mock(DispatchStore.class);var publisher=mock(EventPublicationPort.class);
        var c=new DispatchStore.Claim(UUID.randomUUID(),"EVENT","bad",UUID.randomUUID(),1);
        when(store.claim(any(),any())).thenReturn(Optional.of(c),Optional.empty());
        doThrow(new DeliveryFailure(DeliveryFailure.Kind.PERMANENT)).when(publisher).publish("bad",false);
        new OutboxDispatcherService(store,publisher,clock,retry).dispatch(1);
        verify(store).failed(eq(c),any(),eq(true));
    }
    @Test void deadLetterBrokerFailureKeepsDurableSource(){
        var store=mock(DispatchStore.class);var publisher=mock(EventPublicationPort.class);
        var c=new DispatchStore.Claim(UUID.randomUUID(),"DEAD","safe",UUID.randomUUID(),20);
        when(store.claim(any(),any())).thenReturn(Optional.of(c));
        doThrow(new DeliveryFailure(DeliveryFailure.Kind.TRANSIENT)).when(publisher).publish("safe",true);
        new OutboxDispatcherService(store,publisher,clock,retry).dispatch(1);
        verify(store).failed(eq(c),any(),eq(true));verify(store,never()).published(any(),any());
    }
    @Test void backoffIsExponentialCappedAndJitterBounded(){
        assertThat(retry.delay(1)).isEqualTo(Duration.ofSeconds(30));
        assertThat(retry.delay(2)).isEqualTo(Duration.ofSeconds(60));
        assertThat(retry.delay(100)).isEqualTo(Duration.ofSeconds(1800));
        assertThat(new RetryPolicy(()->0).delay(1)).isEqualTo(Duration.ofSeconds(24));
        assertThat(new RetryPolicy(()->1).delay(1)).isEqualTo(Duration.ofSeconds(36));
    }
    @Test void unknownExternalOutcomeIsParkedWithoutAutomaticRetry(){
        var inbox=mock(NotificationInbox.class);var sink=mock(NotificationEffect.class);var codec=mock(EventCodec.class);
        var w=new NotificationInbox.Work(UUID.randomUUID(),UUID.randomUUID(),"{}",1);
        when(inbox.claim(any(),any())).thenReturn(Optional.of(w));when(inbox.current(w)).thenReturn(true);
        doThrow(new DeliveryFailure(DeliveryFailure.Kind.UNKNOWN)).when(sink).deliver(null);
        new NotificationWorker(inbox,sink,codec,clock,retry).dispatch(1);
        verify(inbox).failed(eq(w),any(),eq(true),eq(true));verify(inbox,never()).completed(any(),any());
    }
}
