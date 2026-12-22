package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import com.example.reservations.domain.exception.*;
import com.example.reservations.application.port.out.ReservationStore;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.util.stream.Collectors;

@Component
public class ReservationPersistenceAdapter implements ReservationStore {
    private final ReservaRepository reservas;
    private final PersistenceMapper mapper;
    private final EntityManager em;
    private final ObjectMapper json;
    private final TransactionTemplate writes;
    private final TransactionTemplate reads;
    public ReservationPersistenceAdapter(ReservaRepository reservas, PersistenceMapper mapper, EntityManager em,
                                         ObjectMapper json, PlatformTransactionManager txManager) {
        this.reservas = reservas; this.mapper = mapper; this.em = em; this.json = json;
        writes = new TransactionTemplate(txManager);
        // El puerto es una unidad de trabajo completa; se captura también el fallo de commit.
        writes.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // Tope de la transacción de escritura: es el tramo reservado (RequestBudget.WRITE_RESERVE) del plazo de la petición.
        writes.setTimeout(1);
        reads = new TransactionTemplate(txManager);
        reads.setReadOnly(true);
        reads.setTimeout(1);
    }
    @Override public Optional<Reserva> findById(Long id) {
        RequestBudget.checkpoint();
        return reads.execute(status -> reservas.findDetailedById(id).map(mapper::toDomain));
    }
    @Override public Optional<Reserva> findByIdempotencyKey(Long usuarioId, String idempotencyKey) {
        RequestBudget.checkpoint();
        return reads.execute(status -> reservas.findDetailedByUsuario_IdAndIdempotencyKey(usuarioId, idempotencyKey).map(mapper::toDomain));
    }
    @Override public Reserva saveWithEvent(Reserva candidate, long expectedVersion, ReservationEvent event) {
        validate(candidate, expectedVersion, event);
        RequestBudget.checkpoint();
        try {
            return writes.execute(status -> write(candidate, expectedVersion, event));
        } catch (OptimisticLockingFailureException | OptimisticLockException ex) {
            throw new VersionConflictException();
        } catch (DataAccessException | jakarta.persistence.PersistenceException ex) {
            if (isIdempotencyConflict(ex)) throw new DuplicateReservationException();
            throw new com.example.reservations.domain.exception.PersistenceException(ex);
        }
    }
    private Reserva write(Reserva candidate, long expectedVersion, ReservationEvent event) {
        UsuarioJpa usuario = em.getReference(UsuarioJpa.class, candidate.usuario().id());
        ItinerarioJpa itinerario = em.getReference(ItinerarioJpa.class, candidate.itinerario().id());
        Set<PasajeroJpa> pasajeros = candidate.pasajeros().stream()
                .map(p -> em.getReference(PasajeroJpa.class, p.id())).collect(Collectors.toSet());
        ReservaJpa entity;
        if (expectedVersion == -1) {
            entity = mapper.newEntity(candidate, usuario, itinerario, pasajeros);
            entity = reservas.saveAndFlush(entity);
        } else {
            entity = reservas.findDetailedById(candidate.id())
                    .orElseThrow(() -> new ReservationNotFoundException(candidate.id()));
            if (entity.getVersion() != expectedVersion) throw new VersionConflictException();
            if (!entity.getIdempotencyKey().equals(candidate.idempotencyKey()))
                throw new IllegalArgumentException("La clave de idempotencia es inmutable");
            mapper.apply(candidate, entity, usuario, itinerario, pasajeros);
            reservas.flush();
        }
        Reserva persisted = mapper.toDomain(entity);
        if (persisted.version() != candidate.version())
            throw new IllegalArgumentException("La operación no representa un cambio de reserva");
        ReservationEvent savedEvent = event.withReservation(persisted);
        OutboxJpa outbox = new OutboxJpa();
        outbox.id = event.eventId(); outbox.reservaId = persisted.id(); outbox.reservaVersion = persisted.version();
        outbox.tipo = event.type().name(); outbox.occurredAt = event.occurredAt();
        try {
            outbox.payload = json.writeValueAsString(Map.of("eventId", savedEvent.eventId(), "type", savedEvent.type(),
                    "reservationId", persisted.id(), "reservationVersion", persisted.version(), "occurredAt", savedEvent.occurredAt()));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("No se pudo serializar el evento de integración", ex)  /* defecto, no indisponibilidad: 500 (auditoría O-03) */;
        }
        var integration = new com.example.reservations.application.messaging.IntegrationEvent(savedEvent.eventId(),
                "reservation." + switch(savedEvent.type()) { case CREATED -> "created"; case MODIFIED -> "modified"; case CANCELLED -> "cancelled"; },
                1, savedEvent.occurredAt(),
                // Docs/19 §0: antes era el id del propio evento; ahora el de la petición que lo originó, para poder seguirlo hasta el consumo.
                com.example.reservations.infrastructure.logging.Correlation.currentUuid().orElse(savedEvent.eventId()), "reservations",
                new com.example.reservations.application.messaging.IntegrationEvent.Payload(persisted.id().toString(),persisted.usuario().id().toString(),persisted.version(),
                        new com.example.reservations.application.messaging.IntegrationEvent.ItineraryRef(persisted.itinerario().id().toString())));
        try {
            em.createNativeQuery("INSERT INTO outbox_message(id,destination,payload,occurred_at) VALUES (:id,'EVENT',cast(:payload as jsonb),:at)")
                    .setParameter("id",savedEvent.eventId()).setParameter("payload",json.writeValueAsString(integration)).setParameter("at",savedEvent.occurredAt()).executeUpdate();
        } catch (JsonProcessingException ex) { throw new IllegalStateException("No se pudo serializar el evento de integración", ex)  /* defecto, no indisponibilidad: 500 (auditoría O-03) */; }
        em.persist(outbox);
        em.flush();
        em.createNativeQuery("INSERT INTO reservation_security_audit(event_id,actor_id,reserva_id,operation,previous_version,resulting_version,occurred_at) VALUES (:event,:actor,:reservation,:operation,:previous,:result,:at)")
                .setParameter("event", event.eventId()).setParameter("actor", event.actorId()).setParameter("reservation", persisted.id())
                .setParameter("operation", event.type().name()).setParameter("previous", expectedVersion)
                .setParameter("result", persisted.version()).setParameter("at", event.occurredAt()).executeUpdate();
        return persisted;
    }
    private void validate(Reserva candidate, long expectedVersion, ReservationEvent event) {
        Objects.requireNonNull(candidate); Objects.requireNonNull(event);
        if (!candidate.equals(event.reservation())) throw new IllegalArgumentException("Evento de otra reserva");
        if (expectedVersion == -1) {
            if (candidate.id() != null || candidate.version() != 0 || event.type() != ReservationEvent.Type.CREATED)
                throw new IllegalArgumentException("Alta inválida");
        } else {
            if (expectedVersion < 0 || candidate.id() == null || candidate.version() != Math.incrementExact(expectedVersion)
                    || event.type() == ReservationEvent.Type.CREATED)
                throw new IllegalArgumentException("Actualización inválida");
            boolean cancelled = candidate.estado() == Reserva.Estado.CANCELADA;
            if (cancelled != (event.type() == ReservationEvent.Type.CANCELLED))
                throw new IllegalArgumentException("Tipo de evento incompatible con el estado");
        }
    }
    private boolean isIdempotencyConflict(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && "uq_reserva_idempotency".equals(violation.getConstraintName())) return true;
        }
        return false;
    }
}
