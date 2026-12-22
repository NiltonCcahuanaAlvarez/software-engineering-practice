package com.example.reservations.infrastructure.adapter.out.airport;

import com.example.reservations.application.exception.ExternalCatalogException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.util.Objects;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.CIRCUIT_OPEN;

/** Circuito sobre cada intento real. Con el circuito abierto la llamada no se ejecuta y se informa CIRCUIT_OPEN. */
public final class CircuitBreakingCityLookupClient implements CityLookupClient {
    private final CityLookupClient delegate;
    private final CircuitBreaker breaker;
    public CircuitBreakingCityLookupClient(CityLookupClient delegate, CircuitBreaker breaker) {
        this.delegate = Objects.requireNonNull(delegate);
        this.breaker = Objects.requireNonNull(breaker);
    }
    @Override public boolean exists(String airportCode) {
        try {
            return breaker.executeSupplier(() -> delegate.exists(airportCode));
        } catch (CallNotPermittedException open) {
            throw new ExternalCatalogException(CIRCUIT_OPEN, null);
        }
    }
}
