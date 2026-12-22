-- Extensiones necesarias que NO estaban en el DDL adjunto.
-- V1/V2 se aplican juntas sobre una base nueva. Si V1 ya tiene datos, definir
-- primero su moneda real; esta migración falla antes que inventar un precio/moneda.
ALTER TABLE itinerario ADD COLUMN moneda VARCHAR(3) NOT NULL;
ALTER TABLE itinerario ADD CONSTRAINT ck_itinerario_moneda CHECK (moneda ~ '^[A-Z]{3}$');

ALTER TABLE reserva ADD COLUMN estado VARCHAR(16) NOT NULL DEFAULT 'ACTIVA';
ALTER TABLE reserva ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE reserva ADD CONSTRAINT ck_reserva_estado CHECK (estado IN ('ACTIVA', 'CANCELADA'));
ALTER TABLE reserva ADD CONSTRAINT ck_reserva_version CHECK (version >= 0);

CREATE TABLE reservation_outbox (
    id UUID PRIMARY KEY,
    reserva_id BIGINT NOT NULL REFERENCES reserva(id),
    reserva_version BIGINT NOT NULL CHECK (reserva_version >= 0),
    tipo VARCHAR(16) NOT NULL CHECK (tipo IN ('CREATED', 'MODIFIED', 'CANCELLED')),
    payload JSONB NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_outbox_reserva_version UNIQUE (reserva_id, reserva_version)
);

CREATE INDEX idx_outbox_pending ON reservation_outbox(occurred_at, id)
    WHERE published_at IS NULL;
