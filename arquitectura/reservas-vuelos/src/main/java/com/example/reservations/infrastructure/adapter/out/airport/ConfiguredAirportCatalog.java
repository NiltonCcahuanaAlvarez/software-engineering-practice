package com.example.reservations.infrastructure.adapter.out.airport;
import com.example.reservations.application.port.out.AirportCatalog;
import java.util.Set;
/** Catálogo explícito para desarrollo; vacío rechaza todo, no inventa aeropuertos. */
public final class ConfiguredAirportCatalog implements AirportCatalog {
    private final Set<String> codes;
    public ConfiguredAirportCatalog(Set<String> codes) { this.codes = Set.copyOf(codes); }
    @Override public boolean exists(String airportCode) { return codes.contains(airportCode); }
}
