package com.example.reservations.infrastructure.adapter.out.persistence;
import org.springframework.data.jpa.repository.JpaRepository;
interface UsuarioRepository extends JpaRepository<UsuarioJpa, Long> {
}
