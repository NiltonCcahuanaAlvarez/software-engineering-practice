package com.example.reservations.infrastructure.adapter.out.airport;

/** Cliente remoto interno del adaptador. El núcleo continúa usando AirportCatalog. */
@FunctionalInterface
public interface CityLookupClient {
    /** Busca la ciudad servida por el código del aeropuerto. Ausencia confirmada = false; fallo = excepción. */
    boolean exists(String airportCode);
}
