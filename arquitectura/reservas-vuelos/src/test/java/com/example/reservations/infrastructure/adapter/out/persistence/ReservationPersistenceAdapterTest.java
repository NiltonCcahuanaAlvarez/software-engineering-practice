package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import com.example.reservations.domain.exception.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.*;
import org.springframework.dao.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.SimpleTransactionStatus;
import java.sql.SQLException;
import java.util.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ReservationPersistenceAdapterTest {
    ReservaRepository repository = mock(ReservaRepository.class);
    PersistenceMapper mapper = mock(PersistenceMapper.class);
    EntityManager em = mock(EntityManager.class);
    ObjectMapper json = mock(ObjectMapper.class);
    PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
    ReservationPersistenceAdapter adapter;
    @BeforeEach void setup() {
        when(tx.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());
        adapter = new ReservationPersistenceAdapter(repository, mapper, em, json, tx);
    }
    @Test void rejectsInconsistentWriteContractsBeforeTransaction() {
        Reserva r = nueva("key");
        assertThatIllegalArgumentException().isThrownBy(() -> adapter.saveWithEvent(r, -2, event(r, ReservationEvent.Type.CREATED)));
        assertThatIllegalArgumentException().isThrownBy(() -> adapter.saveWithEvent(persisted(), -1, event(persisted(), ReservationEvent.Type.CREATED)));
        assertThatIllegalArgumentException().isThrownBy(() -> adapter.saveWithEvent(r, -1, event(r, ReservationEvent.Type.CANCELLED)));
        assertThatIllegalArgumentException().isThrownBy(() -> adapter.saveWithEvent(r, -1, event(nueva("other"), ReservationEvent.Type.CREATED)));
        Reserva cancelled = persisted().cancelar();
        assertThatIllegalArgumentException().isThrownBy(() -> adapter.saveWithEvent(cancelled, 0, event(cancelled, ReservationEvent.Type.MODIFIED)));
        assertThatIllegalArgumentException().isThrownBy(() -> adapter.saveWithEvent(cancelled, 0, event(cancelled, ReservationEvent.Type.CREATED)));
        verify(tx, never()).getTransaction(any());
    }
    @Test void onlyIdempotencyConstraintBecomesDuplicateError() {
        Reserva r = nueva("key");
        for (String constraint : List.of("uq_reserva_idempotency", "fk_reserva_usuario")) {
            ConstraintViolationException cause = new ConstraintViolationException("constraint", new SQLException("failure", "23505"), constraint);
            doThrow(new DataIntegrityViolationException("failure", cause)).when(repository).saveAndFlush(any());
            Class<? extends Throwable> expected = constraint.equals("uq_reserva_idempotency")
                    ? DuplicateReservationException.class : PersistenceException.class;
            assertThatThrownBy(() -> adapter.saveWithEvent(r, -1, event(r, ReservationEvent.Type.CREATED))).isInstanceOf(expected);
        }
        verify(tx, times(2)).rollback(any());
    }
    @Test void translatesOptimisticFailure() {
        Reserva r = nueva("key");
        when(repository.saveAndFlush(any())).thenThrow(new OptimisticLockingFailureException("race"));
        assertThatThrownBy(() -> adapter.saveWithEvent(r, -1, event(r, ReservationEvent.Type.CREATED)))
                .isInstanceOf(VersionConflictException.class);
    }
    @Test void serializationFailureRollsBackReservation() throws Exception {
        Reserva r = nueva("key");
        ReservaJpa entity = new ReservaJpa();
        when(repository.saveAndFlush(any())).thenReturn(entity);
        when(mapper.toDomain(entity)).thenReturn(persisted());
        when(json.writeValueAsString(any())).thenThrow(new JsonProcessingException("cannot serialize") {});
        // Auditoría O-03: un defecto de serialización es un 500, no una indisponibilidad reintentable (PersistenceException -> 503).
        assertThatThrownBy(() -> adapter.saveWithEvent(r, -1, event(r, ReservationEvent.Type.CREATED)))
                .isInstanceOf(IllegalStateException.class).isNotInstanceOf(PersistenceException.class)
                .hasCauseInstanceOf(JsonProcessingException.class);
        verify(tx).rollback(any());
        verify(em, never()).persist(any());
    }
    @Test void readsMapInsideTransaction() {
        ReservaJpa entity = new ReservaJpa();
        when(repository.findDetailedById(1L)).thenReturn(Optional.of(entity));
        when(mapper.toDomain(entity)).thenReturn(persisted());
        assertThat(adapter.findById(1L)).contains(persisted());
        assertThat(adapter.findById(2L)).isEmpty();
        verify(tx, times(2)).commit(any());
    }
}
