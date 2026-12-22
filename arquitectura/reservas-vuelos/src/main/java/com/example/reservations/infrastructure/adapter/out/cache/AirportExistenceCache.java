package com.example.reservations.infrastructure.adapter.out.cache;

import java.util.Optional;

/** Sólo códigos públicos y booleanos. Nunca admite reservas, pasajeros, pagos ni DTOs arbitrarios. */
public interface AirportExistenceCache {
    Optional<Boolean> get(String code);
    void put(String code, boolean exists);
    void invalidate(String code);
    long size();
    long evictions();
    static void validateCode(String code) {
        if (code == null || !code.matches("[A-Za-z0-9_-]{1,10}"))
            throw new IllegalArgumentException("Código de aeropuerto inválido");
    }
}
