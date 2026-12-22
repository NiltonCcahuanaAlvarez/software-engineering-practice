CREATE TABLE usuario (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY
);


CREATE TABLE pasajero (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    nombre VARCHAR(100) NOT NULL,
    apellido VARCHAR(100) NOT NULL,
    fecha_nacimiento DATE NOT NULL
);


CREATE TABLE segmento (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    origen VARCHAR(10) NOT NULL,
    destino VARCHAR(10) NOT NULL,
    aerolinea VARCHAR(100) NOT NULL,
    fecha TIMESTAMP NOT NULL,

    CHECK (origen <> destino)
);


CREATE TABLE itinerario (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,

    precio NUMERIC(12, 2) NOT NULL,

    CHECK (precio >= 0)
);


CREATE TABLE itinerario_segmento (
    itinerario_id BIGINT NOT NULL,
    segmento_id BIGINT NOT NULL,
    orden INTEGER NOT NULL,

    PRIMARY KEY (itinerario_id, segmento_id),

    CONSTRAINT fk_itinerario_segmento_itinerario
        FOREIGN KEY (itinerario_id)
        REFERENCES itinerario(id),

    CONSTRAINT fk_itinerario_segmento_segmento
        FOREIGN KEY (segmento_id)
        REFERENCES segmento(id),

    CONSTRAINT uq_itinerario_orden
        UNIQUE (itinerario_id, orden),

    CHECK (orden > 0)
);


CREATE TABLE reserva (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,

    usuario_id BIGINT NOT NULL,
    itinerario_id BIGINT NOT NULL,

    idempotency_key VARCHAR(100) NOT NULL,

    CONSTRAINT fk_reserva_usuario
        FOREIGN KEY (usuario_id)
        REFERENCES usuario(id),

    CONSTRAINT fk_reserva_itinerario
        FOREIGN KEY (itinerario_id)
        REFERENCES itinerario(id),

    CONSTRAINT uq_reserva_idempotency
        UNIQUE (idempotency_key)
);


CREATE TABLE reserva_pasajero (
    reserva_id BIGINT NOT NULL,
    pasajero_id BIGINT NOT NULL,

    PRIMARY KEY (reserva_id, pasajero_id),

    CONSTRAINT fk_reserva_pasajero_reserva
        FOREIGN KEY (reserva_id)
        REFERENCES reserva(id),

    CONSTRAINT fk_reserva_pasajero_pasajero
        FOREIGN KEY (pasajero_id)
        REFERENCES pasajero(id)
);

CREATE INDEX idx_reserva_usuario
ON reserva(usuario_id);

CREATE INDEX idx_reserva_itinerario
ON reserva(itinerario_id);

CREATE INDEX idx_reserva_pasajero_pasajero
ON reserva_pasajero(pasajero_id);

CREATE INDEX idx_itinerario_segmento_segmento
ON itinerario_segmento(segmento_id);

