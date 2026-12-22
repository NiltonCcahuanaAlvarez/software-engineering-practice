package com.example.reservations.application.messaging;
import com.example.reservations.application.port.out.*;
import java.time.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
public final class NotificationConsumerService {
    private final NotificationInbox inbox; private final EventCodec codec; private final Clock clock; private final LogContext logContext;
    public NotificationConsumerService(NotificationInbox inbox, EventCodec codec, Clock clock) { this(inbox,codec,clock,LogContext.NONE); }
    public NotificationConsumerService(NotificationInbox inbox, EventCodec codec, Clock clock, LogContext logContext) {
        this.inbox=inbox;this.codec=codec;this.clock=clock;this.logContext=logContext;
    }
    public void receive(byte[] bytes) {
        IntegrationEvent event;
        try { event=codec.decode(bytes); }
        catch (IllegalArgumentException ex) {
            String safe=codec.tombstone(bytes);
            // Sin evento decodificable no hay correlación del mensaje: queda con la del ciclo que lo leyó. El almacén registra y cuenta la cuarentena.
            inbox.quarantine(UUID.nameUUIDFromBytes(safe.getBytes(StandardCharsets.UTF_8)),safe,"INVALID_EVENT",clock.instant());
            return;
        }
        try (var ignored = logContext.with(event.correlationId())) {
            // El almacén decide el resultado (aceptado, reemplazado, duplicado o en cuarentena) y es quien lo registra y lo cuenta.
            inbox.accept(event,clock.instant());
        }
    }
}
