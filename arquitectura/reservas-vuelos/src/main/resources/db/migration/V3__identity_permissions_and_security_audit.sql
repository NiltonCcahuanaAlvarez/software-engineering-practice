-- No se infiere identidad ni permisos a partir de reservas antiguas.
CREATE TABLE identity_binding (
    issuer VARCHAR(512) NOT NULL,
    subject VARCHAR(255) NOT NULL,
    usuario_id BIGINT NOT NULL REFERENCES usuario(id),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (issuer, subject)
);
CREATE INDEX idx_identity_binding_user ON identity_binding(usuario_id);
CREATE TABLE usuario_pasajero_permiso (
    usuario_id BIGINT NOT NULL REFERENCES usuario(id),
    pasajero_id BIGINT NOT NULL REFERENCES pasajero(id),
    PRIMARY KEY (usuario_id, pasajero_id)
);
ALTER TABLE reserva DROP CONSTRAINT uq_reserva_idempotency;
ALTER TABLE reserva ADD CONSTRAINT uq_reserva_idempotency UNIQUE (usuario_id, idempotency_key);
CREATE TABLE reservation_security_audit (
    event_id UUID PRIMARY KEY,
    actor_id BIGINT,
    reserva_id BIGINT NOT NULL,
    operation VARCHAR(16) NOT NULL,
    previous_version BIGINT NOT NULL,
    resulting_version BIGINT NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_security_audit_resource ON reservation_security_audit(reserva_id, occurred_at);
-- La outbox histórica contenía pasajeros. Minimizar también los eventos ya existentes.
UPDATE reservation_outbox SET payload = jsonb_build_object(
    'eventId', id, 'type', tipo, 'reservationId', reserva_id,
    'reservationVersion', reserva_version, 'occurredAt', occurred_at);
