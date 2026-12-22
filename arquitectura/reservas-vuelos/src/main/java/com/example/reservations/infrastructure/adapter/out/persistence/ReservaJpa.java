package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
import java.util.*;
@Entity @Table(name = "reserva",
        uniqueConstraints = @UniqueConstraint(name = "uq_reserva_idempotency", columnNames = {"usuario_id", "idempotency_key"}))
public class ReservaJpa {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usuario_id", nullable = false) UsuarioJpa usuario;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "itinerario_id", nullable = false) ItinerarioJpa itinerario;
    // Sin cascadas: los pasajeros pertenecen al maestro y pueden estar en varias reservas.
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "reserva_pasajero", joinColumns = @JoinColumn(name = "reserva_id"),
            inverseJoinColumns = @JoinColumn(name = "pasajero_id"))
    Set<PasajeroJpa> pasajeros = new HashSet<>();
    @Column(name = "idempotency_key", nullable = false, length = 100, updatable = false) String idempotencyKey;
    @Column(nullable = false, length = 16) String estado;
    @Version @Column(nullable = false) Long version;
    protected ReservaJpa() {}
    public Long getId() { return id; }
    public UsuarioJpa getUsuario() { return usuario; }
    public ItinerarioJpa getItinerario() { return itinerario; }
    public Set<PasajeroJpa> getPasajeros() { return pasajeros; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getEstado() { return estado; }
    public Long getVersion() { return version; }
}
