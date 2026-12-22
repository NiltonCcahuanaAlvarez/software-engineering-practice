package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.*;
@Entity @Table(name = "itinerario")
public class ItinerarioJpa {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(nullable = false, precision = 12, scale = 2) BigDecimal precio;
    @Column(nullable = false, length = 3) String moneda;
    @OneToMany(mappedBy = "itinerario", fetch = FetchType.LAZY)
    @OrderBy("orden ASC")
    List<ItinerarioSegmentoJpa> segmentos = new ArrayList<>();
    protected ItinerarioJpa() {}
    public Long getId() { return id; }
    public BigDecimal getPrecio() { return precio; }
    public String getMoneda() { return moneda; }
    public List<ItinerarioSegmentoJpa> getSegmentos() { return segmentos; }
}
