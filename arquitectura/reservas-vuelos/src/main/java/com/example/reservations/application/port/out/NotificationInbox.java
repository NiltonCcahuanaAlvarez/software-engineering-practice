package com.example.reservations.application.port.out;
import com.example.reservations.application.messaging.IntegrationEvent;
import java.time.*;
import java.util.*;
public interface NotificationInbox {
    void accept(IntegrationEvent event, Instant now);
    void quarantine(UUID id, String safePayload, String reason, Instant now);
    /** {@code correlationId}, {@code type} y {@code occurredAt} salen del propio mensaje (null si no los trae). */
    record Work(UUID id, UUID token, String payload, int attempts, UUID correlationId, String type, Instant occurredAt) {
        public Work(UUID id, UUID token, String payload, int attempts) { this(id, token, payload, attempts, null, null, null); }
    }
    Optional<Work> claim(Instant now, Duration lease);
    boolean current(Work work);
    void completed(Work work, Instant now);
    void failed(Work work, Instant nextAttempt, boolean terminal, boolean unknown);
}
