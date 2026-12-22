package com.example.reservations.infrastructure.adapter.out.airport;

import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.slf4j.LoggerFactory;
import java.time.Duration;
import java.util.Objects;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.DEADLINE;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.TRANSPORT;

/**
 * Capa más cercana al transporte: recorta el timeout de cada intento a lo que queda del plazo de la petición.
 * Un timeout provocado por ese recorte es ambiguo (el catálogo pudo haber respondido a tiempo), así que se informa
 * como DEADLINE y no cuenta contra el circuito.
 */
public final class BudgetedCityLookupClient implements CityLookupClient {
    private final CityLookupClient delegate;
    private final Duration readTimeout;
    private final MeterRegistry meters;
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger("dependency.catalog");
    public BudgetedCityLookupClient(CityLookupClient delegate, Duration readTimeout) {
        this(delegate, readTimeout, new SimpleMeterRegistry());
    }
    public BudgetedCityLookupClient(CityLookupClient delegate, Duration readTimeout, MeterRegistry meters) {
        this.delegate = Objects.requireNonNull(delegate);
        this.readTimeout = Objects.requireNonNull(readTimeout);
        this.meters = Objects.requireNonNull(meters);
    }
    @Override public boolean exists(String airportCode) {
        Duration allowed;
        try {
            allowed = RequestBudget.catalogAttemptTimeout(readTimeout).orElseThrow(() -> new ExternalCatalogException(DEADLINE, null));
        } catch (ExternalCatalogException deadline) { record("deadline", 0); throw deadline; }
        long started = System.nanoTime();
        String outcome = "ok";
        try (var ignored = RequestBudget.attemptTimeout(allowed)) {
            boolean found = delegate.exists(airportCode);
            if (!found) outcome = "not_found";
            return found;
        } catch (ExternalCatalogException ex) {
            ExternalCatalogException thrown = ex;
            if (ex.kind() == TRANSPORT && allowed.compareTo(readTimeout) < 0) thrown = new ExternalCatalogException(DEADLINE, null);
            outcome = outcome(thrown.kind());
            // Sólo el fallo deja registro: el éxito es el caso normal y lo cuenta la métrica (docs/19 §3.2). Nunca el código de ciudad.
            LOG.atWarn().addKeyValue("event", "dependency.call").addKeyValue("dependency", "catalog").addKeyValue("outcome", outcome)
                    .addKeyValue("duration_ms", (System.nanoTime() - started) / 1_000_000).log("Llamada al catálogo fallida");
            throw thrown;
        } finally {
            record(outcome, System.nanoTime() - started);
        }
    }
    private static String outcome(ExternalCatalogException.Kind kind) {
        return switch (kind) {
            case CLIENT_ERROR -> "client_error";
            case SERVER_ERROR -> "upstream_error";
            case TRANSPORT -> "transport";
            case INVALID_RESPONSE -> "invalid_response";
            case DEADLINE -> "deadline";
            // Se generan en las capas de arriba (bulkhead, circuito); si llegaran aquí se cuentan por su nombre, sin salir del conjunto.
            case SATURATED -> "saturated";
            case CIRCUIT_OPEN -> "circuit_open";
        };
    }
    private void record(String outcome, long nanos) {
        RequestBudget.countCatalogCall();
        RequestBudget.chargeStage(RequestBudget.Stage.CATALOG, nanos);
        Timer.builder("reservations.catalog.calls").tag("outcome", outcome)
                .serviceLevelObjectives(Duration.ofMillis(50), Duration.ofMillis(100), Duration.ofMillis(250), Duration.ofMillis(500),
                        Duration.ofSeconds(1), Duration.ofSeconds(2))
                .register(meters).record(Duration.ofNanos(nanos));
    }
}
