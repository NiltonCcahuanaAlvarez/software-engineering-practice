package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.application.port.out.ReservationQueryPort;
import com.example.reservations.domain.model.Reserva;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Predicate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;
import java.util.*;
@Component
public class ReservationQueryPersistenceAdapter implements ReservationQueryPort {
    private final EntityManager em;
    private final ReservaRepository repository;
    private final PersistenceMapper mapper;
    public ReservationQueryPersistenceAdapter(EntityManager em, ReservaRepository repository, PersistenceMapper mapper) {
        this.em = em; this.repository = repository; this.mapper = mapper;
    }
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 1)
    public List<Reserva> findAfter(Long usuarioId, Reserva.Estado estado, long afterId, int maxResults) {
        if (afterId < 0 || maxResults < 1 || maxResults > 101) throw new IllegalArgumentException("Paginación inválida");
        com.example.reservations.infrastructure.resilience.RequestBudget.checkpoint();
        var cb = em.getCriteriaBuilder();
        var query = cb.createQuery(Long.class);
        var root = query.from(ReservaJpa.class);
        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.greaterThan(root.get("id"), afterId));
        if (usuarioId != null) predicates.add(cb.equal(root.get("usuario").get("id"), usuarioId));
        if (estado != null) predicates.add(cb.equal(root.get("estado"), estado.name()));
        query.select(root.get("id")).where(predicates.toArray(Predicate[]::new)).orderBy(cb.asc(root.get("id")));
        List<Long> ids = em.createQuery(query).setMaxResults(maxResults).getResultList();
        if (ids.isEmpty()) return List.of();
        // La paginación se aplica antes de cargar colecciones; nunca paginar un JOIN FETCH.
        return repository.findAllDetailedByIdIn(ids).stream()
                .sorted(Comparator.comparing(ReservaJpa::getId)).map(mapper::toDomain).toList();
    }
}
