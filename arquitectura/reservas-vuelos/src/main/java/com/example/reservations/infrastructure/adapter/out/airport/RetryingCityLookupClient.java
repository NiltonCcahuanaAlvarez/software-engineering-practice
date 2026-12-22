package com.example.reservations.infrastructure.adapter.out.airport;

import com.example.reservations.application.exception.ExternalCatalogException;
import io.github.resilience4j.retry.Retry;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.DEADLINE;

/**
 * Reintenta sólo este GET (idempotente). Qué se reintenta lo decide FailurePolicies.catalogRetryable:
 * transitorios sí; 500, 429, 4xx, respuestas inválidas, plazo agotado y circuito abierto no.
 *
 * <p>Si el plazo corta un reintento después de que un intento real ya hubiera fallado, se informa ese fallo real
 * (p. ej. TRANSPORT) y no DEADLINE: DEADLINE sólo significa "no hubo tiempo" y escondería que el catálogo no contesta
 * (auditoría H1: etiqueta del fallback y diagnóstico).
 */
public final class RetryingCityLookupClient implements CityLookupClient {
    private final CityLookupClient delegate;
    private final Retry retry;
    public RetryingCityLookupClient(CityLookupClient delegate, Retry retry) {
        this.delegate = Objects.requireNonNull(delegate);
        this.retry = Objects.requireNonNull(retry);
    }
    @Override public boolean exists(String airportCode) {
        var lastRealFailure = new AtomicReference<ExternalCatalogException>();
        try {
            return retry.executeSupplier(() -> {
                try {
                    return delegate.exists(airportCode);
                } catch (ExternalCatalogException ex) {
                    if (ex.kind() != DEADLINE) lastRealFailure.set(ex);
                    throw ex;
                }
            });
        } catch (ExternalCatalogException ex) {
            if (ex.kind() == DEADLINE && lastRealFailure.get() != null) throw lastRealFailure.get();
            throw ex;
        }
    }
}
