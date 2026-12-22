package com.example.reservations.infrastructure.observability;

import com.example.reservations.application.messaging.IntegrationEvent;
import com.example.reservations.application.port.out.NotificationInbox;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Cuenta lo consumido y mide el lag de extremo a extremo (de {@code occurredAt} a entregado), docs/19 §4.3. */
public final class ObservedNotificationInbox implements NotificationInbox {
    private final NotificationInbox delegate;
    private final MeterRegistry meters;

    public ObservedNotificationInbox(NotificationInbox delegate, MeterRegistry meters) { this.delegate = delegate; this.meters = meters; }

    // accept y quarantine NO se cuentan aquí (auditoría O-06): el decorador no puede ver el resultado interno (cuarentena por edad,
    // conflicto, duplicado); lo cuenta y lo registra JdbcNotificationInbox, que es quien lo decide.
    @Override public void accept(IntegrationEvent event, Instant now) { delegate.accept(event, now); }
    @Override public void quarantine(UUID id, String safePayload, String reason, Instant now) { delegate.quarantine(id, safePayload, reason, now); }
    @Override public Optional<Work> claim(Instant now, Duration lease) { return delegate.claim(now, lease); }
    @Override public boolean current(Work work) { return delegate.current(work); }
    @Override public void completed(Work work, Instant now) {
        delegate.completed(work, now);
        if (work.occurredAt() == null) return;
        Duration lag = Duration.between(work.occurredAt(), now);
        if (lag.isNegative()) return;
        Timer.builder("reservations.messaging.delivery.latency").tag("type", ObservedDispatchStore.type(work.type()))
                .serviceLevelObjectives(Duration.ofSeconds(1), Duration.ofSeconds(5), Duration.ofSeconds(30), Duration.ofMinutes(2),
                        Duration.ofMinutes(5), Duration.ofMinutes(10))
                .register(meters).record(lag);
    }
    @Override public void failed(Work work, Instant nextAttempt, boolean terminal, boolean unknown) {
        delegate.failed(work, nextAttempt, terminal, unknown);
        if (terminal) meters.counter("reservations.messaging.dead", "reason", "INBOX").increment();
    }
}
