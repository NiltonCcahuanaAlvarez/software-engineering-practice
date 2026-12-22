package com.example.reservations.infrastructure.adapter.out.airport;
import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.infrastructure.adapter.out.cache.MemoryAirportExistenceCache;
import com.example.reservations.infrastructure.config.AirportProviderConfiguration;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.DEADLINE;
import static org.assertj.core.api.Assertions.*;

/**
 * Etapa 18, tarea 6: un itinerario con 8 ciudades NO acumula el peor caso de cada una en serie. El catálogo responde, pero
 * lento (600 ms por ciudad): 8 en serie serían 4,8 s, más que todo el plazo del POST (4,0 s). Con el presupuesto, el tramo
 * del catálogo se detiene a tiempo y falla de forma explícita, dejando intacta la reserva para escribir.
 */
class PostCatalogBudgetTest {
    @Test void eightSlowCitiesStopAtTheCatalogSliceInsteadOfSummingEveryCityInSeries() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        var hits = new AtomicInteger();
        server.createContext("/cities", exchange -> {
            hits.incrementAndGet();
            try { Thread.sleep(600); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            byte[] body = "{\"cities\":[{\"airportCode\":\"AA1\",\"name\":\"Ciudad\"}]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            try { exchange.sendResponseHeaders(200, body.length); exchange.getResponseBody().write(body); } catch (java.io.IOException ignored) { }
            exchange.close();
        });
        server.start();
        try {
            new ApplicationContextRunner().withUserConfiguration(AirportProviderConfiguration.class).withPropertyValues(
                    "reservations.airport-provider.enabled=true",
                    "reservations.airport-provider.base-url=http://127.0.0.1:" + server.getAddress().getPort(),
                    "reservations.airport-provider.auth-value=test-token").run(c -> {
                var catalog = new CachingAirportCatalog(new BoundedRemoteAirportCatalog(c.getBean(CityLookupClient.class), 8),
                        new MemoryAirportExistenceCache(Clock.systemUTC(), Duration.ofMinutes(5), Duration.ofSeconds(30), 100));
                int completed = 0;
                Object failure = null;
                long started = System.nanoTime();
                try (var scope = RequestBudget.open(Duration.ofSeconds(4), null)) {
                    for (int city = 1; city <= 8; city++) { catalog.exists("AA" + city); completed++; }
                } catch (ExternalCatalogException e) { failure = e; }
                long elapsedMs = (System.nanoTime() - started) / 1_000_000;
                assertThat(failure).as("las 8 ciudades en serie (4,8 s) no caben en el tramo del catálogo").isInstanceOfSatisfying(
                        ExternalCatalogException.class, e -> assertThat(e.kind()).isEqualTo(DEADLINE));
                // Invariantes del diseño, independientes de la velocidad del equipo (cuántas ciudades caben sí depende de ella):
                assertThat(completed).as("se detiene antes de resolver las 8 en serie").isBetween(1, 7);
                assertThat(hits.get()).as("a lo sumo UNA consulta truncada más allá de las resueltas").isBetween(completed, completed + 1);
                assertThat(elapsedMs).as("termina dentro del plazo de 4 s, dejando la escritura intacta").isLessThan(4_000);
            });
        } finally { server.stop(0); }
    }
}
