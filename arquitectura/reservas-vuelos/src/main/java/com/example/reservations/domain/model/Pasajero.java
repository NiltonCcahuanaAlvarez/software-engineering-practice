package com.example.reservations.domain.model;
import java.time.LocalDate;
import java.util.Objects;
public record Pasajero(Long id, String nombre, String apellido, LocalDate fechaNacimiento) {
    public Pasajero {
        Reglas.id(id);
        Reglas.texto(nombre, 100);
        Reglas.texto(apellido, 100);
        Objects.requireNonNull(fechaNacimiento, "fechaNacimiento");
    }
}
