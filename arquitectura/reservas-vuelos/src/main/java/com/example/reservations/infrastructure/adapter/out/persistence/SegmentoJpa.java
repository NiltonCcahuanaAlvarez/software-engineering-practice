package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
import java.time.LocalDateTime;
@Entity @Table(name = "segmento")
public class SegmentoJpa {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(nullable = false, length = 10) String origen;
    @Column(nullable = false, length = 10) String destino;
    @Column(nullable = false, length = 100) String aerolinea;
    @Column(nullable = false) LocalDateTime fecha;
    protected SegmentoJpa() {}
    public Long getId() { return id; }
    public String getOrigen() { return origen; }
    public String getDestino() { return destino; }
    public String getAerolinea() { return aerolinea; }
    public LocalDateTime getFecha() { return fecha; }
}
