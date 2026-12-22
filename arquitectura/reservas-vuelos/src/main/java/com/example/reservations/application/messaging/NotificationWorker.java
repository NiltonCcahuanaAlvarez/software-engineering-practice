package com.example.reservations.application.messaging;
import com.example.reservations.application.port.out.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.*;
import java.nio.charset.StandardCharsets;
public final class NotificationWorker {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationWorker.class);
    private final NotificationInbox inbox; private final NotificationEffect effect; private final EventCodec codec; private final Clock clock; private final RetryPolicy retry;
    private final LogContext logContext;
    public NotificationWorker(NotificationInbox inbox, NotificationEffect effect, EventCodec codec, Clock clock, RetryPolicy retry) {
        this(inbox, effect, codec, clock, retry, LogContext.NONE);
    }
    public NotificationWorker(NotificationInbox inbox, NotificationEffect effect, EventCodec codec, Clock clock, RetryPolicy retry, LogContext logContext) {
        this.inbox=inbox;this.effect=effect;this.codec=codec;this.clock=clock;this.retry=retry;this.logContext=logContext;
    }
    public void dispatch(int batch) {
        for(int i=0;i<batch;i++) {
            var next=inbox.claim(clock.instant(),Duration.ofSeconds(30)); if(next.isEmpty())return; var w=next.get();
            try (var ignored = logContext.with(w.correlationId())) {
                try {
                    if(w.attempts()>5)throw new DeliveryFailure(DeliveryFailure.Kind.PERMANENT);
                    if(inbox.current(w)) effect.deliver(codec.decode(w.payload().getBytes(StandardCharsets.UTF_8)));
                    inbox.completed(w,clock.instant());
                    LOG.atDebug().addKeyValue("event","messaging.deliver").addKeyValue("messageId",w.id()).addKeyValue("messageType",w.type())
                            .addKeyValue("attempt",w.attempts()).log("Notificación entregada");
                } catch(RuntimeException error) {
                    var kind=error instanceof DeliveryFailure f?f.kind():DeliveryFailure.Kind.TRANSIENT;
                    boolean terminal=kind==DeliveryFailure.Kind.PERMANENT||kind==DeliveryFailure.Kind.UNKNOWN||w.attempts()>=5;
                    inbox.failed(w,clock.instant().plus(retry.delay(w.attempts())),terminal,kind==DeliveryFailure.Kind.UNKNOWN);
                    if (terminal) {
                        LOG.atError().addKeyValue("event","messaging.dead").addKeyValue("messageId",w.id()).addKeyValue("messageType",w.type())
                                .addKeyValue("attempt",w.attempts()).addKeyValue("reason",kind.name()).log("Notificación enviada a revisión manual");
                    } else {
                        LOG.atWarn().addKeyValue("event","messaging.deliver").addKeyValue("messageId",w.id()).addKeyValue("messageType",w.type())
                                .addKeyValue("attempt",w.attempts()).addKeyValue("outcome","transient").log("Falló la entrega; se reintentará");
                    }
                }
            }
        }
    }
}
