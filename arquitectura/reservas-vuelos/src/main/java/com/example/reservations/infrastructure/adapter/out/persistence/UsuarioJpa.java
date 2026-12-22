package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
@Entity @Table(name = "usuario")
public class UsuarioJpa {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    protected UsuarioJpa() {}
    public Long getId() { return id; }
}
