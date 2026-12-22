package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.UUID;
@Entity @Table(name = "reservation_outbox",
        uniqueConstraints = @UniqueConstraint(name = "uq_outbox_reserva_version", columnNames = {"reserva_id", "reserva_version"}))
public class OutboxJpa {
    @Id UUID id;
    @Column(name = "reserva_id", nullable = false) Long reservaId;
    @Column(name = "reserva_version", nullable = false) long reservaVersion;
    @Column(nullable = false, length = 16) String tipo;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false, columnDefinition = "jsonb") String payload;
    @Column(name = "occurred_at", nullable = false) Instant occurredAt;
    @Column(name = "published_at") Instant publishedAt;
    protected OutboxJpa() {}
}
