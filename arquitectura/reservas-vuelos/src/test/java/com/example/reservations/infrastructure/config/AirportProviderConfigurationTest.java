package com.example.reservations.infrastructure.config;

import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.infrastructure.adapter.out.airport.CityLookupClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.*;

class AirportProviderConfigurationTest {
    ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(AirportProviderConfiguration.class);
    @Test void disabledByDefaultAndFailsFastWhenEnabledWithoutCredentials() {
        runner.run(c -> assertThat(c).doesNotHaveBean(CityLookupClient.class));
        runner.withPropertyValues("reservations.airport-provider.enabled=true",
                "reservations.airport-provider.base-url=https://provider.example").run(c -> assertThat(c).hasFailed());
    }
    @Test void realTransportSendsBearerRetriesOnlyTransient503AndNeverFollowsRedirects() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var calls = new AtomicInteger();
        var redirects = new AtomicInteger();
        var status = new AtomicInteger(200);
        var receivedAuth = new java.util.concurrent.atomic.AtomicReference<String>();
        var receivedQuery = new java.util.concurrent.atomic.AtomicReference<String>();
        server.createContext("/cities", exchange -> {
            calls.incrementAndGet();
            receivedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            receivedQuery.set(exchange.getRequestURI().getQuery());
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.getResponseHeaders().add("Retry-After", "0");
            exchange.getResponseHeaders().add("Location", "/redirected");
            byte[] body = "{\"cities\":[{\"airportCode\":\"LIM\",\"name\":\"Lima\"}]}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status.get(), body.length);
            exchange.getResponseBody().write(body); exchange.close();
        });
        server.createContext("/redirected", exchange -> { redirects.incrementAndGet(); exchange.sendResponseHeaders(200, -1); exchange.close(); });
        server.start();
        try {
            runner.withPropertyValues("reservations.airport-provider.enabled=true",
                    "reservations.airport-provider.base-url=http://127.0.0.1:" + server.getAddress().getPort(),
                    "reservations.airport-provider.auth-header=Authorization",
                    "reservations.airport-provider.auth-value=Bearer test-token").run(c -> {
                assertThat(c).hasNotFailed();
                var client = c.getBean(CityLookupClient.class);
                assertThat(client.exists("LIM")).isTrue();
                status.set(503);
                assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                        ex -> assertThat(ex.kind()).isEqualTo(SERVER_ERROR));
                status.set(302);
                assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                        ex -> assertThat(ex.kind()).isEqualTo(INVALID_RESPONSE));
                // 1 (200) + 3 intentos del 503 transitorio + 1 (302: respuesta inválida, no se reintenta).
                assertThat(calls.get()).isEqualTo(5);
                assertThat(redirects.get()).isZero();
                assertThat(receivedAuth.get()).isEqualTo("Bearer test-token");
                assertThat(receivedQuery.get()).isEqualTo("airportCode=LIM");
                assertThat(c.getBean(AirportProviderProperties.class).toString()).doesNotContain("test-token");
            });
        } finally { server.stop(0); }
    }
    @Test void readTimeoutIsDeclaredPerProviderAndATimeoutIsRetriedAsTransient() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        var calls = new AtomicInteger();
        server.createContext("/cities", exchange -> {
            calls.incrementAndGet();
            try { Thread.sleep(1500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            try { exchange.sendResponseHeaders(200, -1); } catch (java.io.IOException ignored) { /* el cliente ya se fue */ }
            exchange.close();
        });
        server.start();
        try {
            runner.withPropertyValues("reservations.airport-provider.enabled=true",
                    "reservations.airport-provider.base-url=http://127.0.0.1:" + server.getAddress().getPort(),
                    "reservations.airport-provider.auth-value=test-token",
                    "reservations.airport-provider.read-timeout=PT0.3S").run(c -> {
                assertThatThrownBy(() -> c.getBean(CityLookupClient.class).exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                        ex -> assertThat(ex.kind()).isEqualTo(TRANSPORT));
                // Sin timeout el servidor acabaría respondiendo 200 y no habría TRANSPORT: el tipo de error ya prueba el timeout.
                assertThat(calls.get()).as("3 intentos, no uno ni cuatro").isEqualTo(3);
            });
        } finally { server.stop(0); }
    }

    @Test void theRequestBudgetCutsTheHttpAttemptShortAndItIsNotRetried() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        var calls = new AtomicInteger();
        server.createContext("/cities", exchange -> {
            calls.incrementAndGet();
            try { Thread.sleep(3000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            try { exchange.sendResponseHeaders(200, -1); } catch (java.io.IOException ignored) { /* el cliente ya se fue */ }
            exchange.close();
        });
        server.start();
        try {
            runner.withPropertyValues("reservations.airport-provider.enabled=true",
                    "reservations.airport-provider.base-url=http://127.0.0.1:" + server.getAddress().getPort(),
                    "reservations.airport-provider.auth-value=test-token",
                    "reservations.airport-provider.read-timeout=PT5S").run(c -> {
                // 1,75 s de plazo − 1,25 s reservados para escribir = ≈0,5 s para este intento (no los 5 s configurados).
                try (var scope = com.example.reservations.infrastructure.resilience.RequestBudget.open(java.time.Duration.ofMillis(1750), null)) {
                    assertThatThrownBy(() -> c.getBean(CityLookupClient.class).exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                            ex -> assertThat(ex.kind()).isEqualTo(DEADLINE));
                }
                assertThat(calls.get()).isEqualTo(1);
                // Sin el recorte por plazo el intento esperaría los 5 s configurados y el servidor (3 s) respondería 200: no habría DEADLINE.
            });
        } finally { server.stop(0); }
    }

    @Test void invalidConfigurationIsRejectedWithoutOpeningConnections() {
        String[] defaults = {"reservations.airport-provider.enabled=true",
                "reservations.airport-provider.base-url=https://provider.example",
                "reservations.airport-provider.auth-value=test-token"};
        for (String invalid : new String[]{
                "reservations.airport-provider.base-url=ftp://provider.example",
                "reservations.airport-provider.base-url=https://user:password@provider.example",
                "reservations.airport-provider.base-url=https://provider.example?token=secret",
                "reservations.airport-provider.base-url=https://provider.example#fragment",
                "reservations.airport-provider.cities-path=https://other.example/cities",
                "reservations.airport-provider.auth-header=Host",
                "reservations.airport-provider.auth-header=bad header",
                "reservations.airport-provider.auth-value=",
                "reservations.airport-provider.max-concurrent=0",
                "reservations.airport-provider.cache-capacity=0",
                "reservations.airport-provider.cache-ttl=PT0S",
                "reservations.airport-provider.cache-ttl=-PT1S",
                "reservations.airport-provider.connect-timeout=PT0S",
                "reservations.airport-provider.connect-timeout=PT1M",
                "reservations.airport-provider.read-timeout=PT0S",
                "reservations.airport-provider.read-timeout=PT5M"}) {
            runner.withPropertyValues(defaults).withPropertyValues(invalid).run(c -> assertThat(c).hasFailed());
        }
    }
}
