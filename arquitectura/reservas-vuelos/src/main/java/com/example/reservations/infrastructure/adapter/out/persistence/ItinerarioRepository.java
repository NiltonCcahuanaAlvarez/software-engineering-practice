package com.example.reservations.infrastructure.adapter.out.persistence;
import org.springframework.data.jpa.repository.JpaRepository;
interface ItinerarioRepository extends JpaRepository<ItinerarioJpa, Long> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"segmentos", "segmentos.segmento"})
    java.util.Optional<ItinerarioJpa> findWithSegmentosById(Long id);
}
