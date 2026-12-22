package com.example.reservations.domain.model;
import java.util.Objects;
final class Reglas {
    private Reglas() {}
    static Long id(Long id) {
        if (Objects.requireNonNull(id, "id") <= 0) throw new com.example.reservations.domain.exception.DomainException("El identificador debe ser positivo");
        return id;
    }
    static String texto(String valor, int max) {
        Objects.requireNonNull(valor, "texto");
        if (valor.isBlank() || valor.length() > max) throw new com.example.reservations.domain.exception.DomainException("Texto vacío o demasiado largo");
        return valor;
    }
}
