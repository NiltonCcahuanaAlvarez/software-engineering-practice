package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
import java.time.LocalDate;
@Entity @Table(name = "pasajero")
public class PasajeroJpa {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(nullable = false, length = 100) String nombre;
    @Column(nullable = false, length = 100) String apellido;
    @Column(name = "fecha_nacimiento", nullable = false) LocalDate fechaNacimiento;
    protected PasajeroJpa() {}
    public Long getId() { return id; }
    public String getNombre() { return nombre; }
    public String getApellido() { return apellido; }
    public LocalDate getFechaNacimiento() { return fechaNacimiento; }
}
