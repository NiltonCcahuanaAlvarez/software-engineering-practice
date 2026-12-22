package com.example.reservations.infrastructure.adapter.out.airport;
import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.infrastructure.config.AirportProviderConfiguration;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;

/**
 * Demostración MANUAL del ciclo de vida del circuito contra un catálogo real en Docker (no forma parte de la suite: su
 * nombre no termina en Test ni IT, así que sólo corre si se pide por nombre).
 *
 * <pre>
 * docker compose --profile catalog up -d --wait api-catalog
 * .\mvnw.cmd -Dtest=CatalogOutageDemo -Dcatalog.demo.seconds=90 test       (terminal 1)
 * docker compose stop  api-catalog                                          (terminal 2, tras ~10 s: el circuito se abre)
 * docker compose start api-catalog                                          (terminal 2, tras ~25 s: se cierra solo)
 * </pre>
 * Imprime una línea por segundo con el estado del circuito, el resultado de la consulta y los fallos de la ventana.
 */
class CatalogOutageDemo {
    @Test void printsTheCircuitWhileTheCatalogIsStoppedAndRestarted() throws Exception {
        String port = System.getProperty("catalog.port", System.getenv().getOrDefault("CATALOG_PORT", "8081"));
        long seconds = Long.getLong("catalog.demo.seconds", 90);
        new ApplicationContextRunner().withUserConfiguration(AirportProviderConfiguration.class).withPropertyValues(
                "reservations.airport-provider.enabled=true",
                "reservations.airport-provider.base-url=http://127.0.0.1:" + port,
                "reservations.airport-provider.auth-value=demo-token").run(context -> {
            var client = context.getBean(CityLookupClient.class);
            var breaker = context.getBean("catalogCircuitBreaker", CircuitBreaker.class);
            long end = System.nanoTime() + seconds * 1_000_000_000L;
            while (System.nanoTime() < end) {
                String outcome;
                try { outcome = client.exists("LIM") ? "existe" : "no existe"; }
                catch (ExternalCatalogException e) { outcome = e.kind().name(); }
                System.out.printf("DEMO %s estado=%-9s resultado=%-12s fallos=%d llamadas=%d%n", LocalTime.now().truncatedTo(ChronoUnit.MILLIS),
                        breaker.getState(), outcome, breaker.getMetrics().getNumberOfFailedCalls(), breaker.getMetrics().getNumberOfBufferedCalls());
                Thread.sleep(1_000);
            }
        });
    }
}
