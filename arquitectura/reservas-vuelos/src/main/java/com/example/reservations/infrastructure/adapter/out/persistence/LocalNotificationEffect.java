package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.application.port.out.NotificationEffect;
import com.example.reservations.application.messaging.IntegrationEvent;
import org.springframework.jdbc.core.JdbcTemplate;
/** Reference consumer effect only: records acceptance, never pretends to send email. */
@org.springframework.stereotype.Component
public final class LocalNotificationEffect implements NotificationEffect {
    private final JdbcTemplate db;
    public LocalNotificationEffect(JdbcTemplate db) { this.db=db; }
    @Override public void deliver(IntegrationEvent event) { db.update("INSERT INTO notification_local_effect(id) VALUES (?) ON CONFLICT DO NOTHING",event.messageId()); }
}
