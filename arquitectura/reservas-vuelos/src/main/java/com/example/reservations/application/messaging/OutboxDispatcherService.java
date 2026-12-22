package com.example.reservations.application.messaging;
import com.example.reservations.application.port.out.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.*;
public final class OutboxDispatcherService {
    /** Pausa tras un destino no disponible; coincide con el primer retraso de RetryPolicy y con el tiempo abierto del circuito. */
    static final Duration UNAVAILABLE_PAUSE = Duration.ofSeconds(30);
    private static final Logger LOG = LoggerFactory.getLogger(OutboxDispatcherService.class);
    private final DispatchStore store; private final EventPublicationPort publisher; private final Clock clock; private final RetryPolicy retry;
    private final LogContext logContext;
    public OutboxDispatcherService(DispatchStore store, EventPublicationPort publisher, Clock clock, RetryPolicy retry) {
        this(store, publisher, clock, retry, LogContext.NONE);
    }
    /** {@code logContext} repone, por mensaje, la correlación de la petición que lo originó (docs/19-observabilidad.md §1.4). */
    public OutboxDispatcherService(DispatchStore store, EventPublicationPort publisher, Clock clock, RetryPolicy retry, LogContext logContext) {
        this.store=store;this.publisher=publisher;this.clock=clock;this.retry=retry;this.logContext=logContext;
    }
    public void dispatch(int batch) {
        for (int i=0;i<batch;i++) {
            var next=store.claim(clock.instant(),Duration.ofSeconds(30)); if(next.isEmpty())return;
            var c=next.get();
            try (var ignored = logContext.with(c.correlationId())) {
                try { if(c.attempts()>5 && c.destination().equals("EVENT"))throw new DeliveryFailure(DeliveryFailure.Kind.PERMANENT); publisher.publish(c.payload(),c.destination().equals("DEAD")); store.published(c,clock.instant());
                    LOG.atDebug().addKeyValue("event","messaging.publish").addKeyValue("messageId",c.id()).addKeyValue("messageType",c.type())
                            .addKeyValue("attempt",c.attempts()).addKeyValue("destination",c.destination()).log("Mensaje publicado"); }
                catch (RuntimeException error) {
                    if (error instanceof DeliveryFailure f && f.kind()==DeliveryFailure.Kind.UNAVAILABLE) {
                        // Una caída del broker no debe agotar los intentos de los mensajes ni retener el hilo con el resto del lote.
                        store.released(c,clock.instant().plus(retry.jittered(UNAVAILABLE_PAUSE)));
                        LOG.atWarn().addKeyValue("event","messaging.publish").addKeyValue("messageId",c.id()).addKeyValue("messageType",c.type())
                                .addKeyValue("outcome","unavailable").log("Destino no disponible; el lote se pausa sin gastar intentos");
                        return;
                    }
                    boolean permanent=error instanceof DeliveryFailure f && f.kind()==DeliveryFailure.Kind.PERMANENT;
                    boolean terminal=permanent || c.attempts()>=5;
                    store.failed(c,clock.instant().plus(retry.delay(c.attempts())),terminal);
                    String reason=permanent?"PERMANENT":error instanceof DeliveryFailure f?f.kind().name():error.getClass().getSimpleName();
                    if (terminal) {
                        // Un hecho de negocio no llegó a quien debía y hace falta una persona: ERROR (docs/19 §2).
                        LOG.atError().addKeyValue("event","messaging.dead").addKeyValue("messageId",c.id()).addKeyValue("messageType",c.type())
                                .addKeyValue("attempt",c.attempts()).addKeyValue("reason",permanent?"PERMANENT":"ATTEMPTS").log("Mensaje enviado a dead letter");
                    } else {
                        LOG.atWarn().addKeyValue("event","messaging.publish").addKeyValue("messageId",c.id()).addKeyValue("messageType",c.type())
                                .addKeyValue("attempt",c.attempts()).addKeyValue("outcome","transient").addKeyValue("reason",reason).log("Falló la publicación; se reintentará");
                    }
                }
            }
        }
    }
}
