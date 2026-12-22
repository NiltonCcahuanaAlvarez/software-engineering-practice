package com.example.reservations.infrastructure.adapter.out.persistence;
import org.springframework.data.jpa.repository.JpaRepository;
interface ReservaRepository extends JpaRepository<ReservaJpa, Long> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"usuario", "itinerario", "pasajeros"})
    java.util.Optional<ReservaJpa> findDetailedById(Long id);
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"usuario", "itinerario", "pasajeros"})
    java.util.List<ReservaJpa> findAllDetailedByIdIn(java.util.List<Long> ids);
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"usuario", "itinerario", "pasajeros"})
    java.util.Optional<ReservaJpa> findDetailedByUsuario_IdAndIdempotencyKey(Long usuarioId, String idempotencyKey);
}
