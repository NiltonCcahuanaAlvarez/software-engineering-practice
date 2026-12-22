package com.example.reservations;
import org.junit.jupiter.api.Test;
import java.io.InputStream;
import java.time.Duration;
import java.util.Properties;
import java.util.HashMap;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import com.example.reservations.infrastructure.resilience.ResilienceProperties;
import static org.assertj.core.api.Assertions.*;

/** Valores de despliegue que no pueden perderse por accidente: cada uno protege una decisión de la auditoría. */
class ApplicationPropertiesTest {
    private static Properties load() throws Exception {
        var properties = new Properties();
        try (InputStream in = ApplicationPropertiesTest.class.getResourceAsStream("/application.properties")) {
            assertThat(in).isNotNull();
            properties.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
        }
        return properties;
    }

    @Test void shutdownIsGracefulAndLongerThanTheSlowestRequest() throws Exception {
        var properties = load();
        assertThat(properties.getProperty("server.shutdown")).as("H4: sin apagado ordenado cada despliegue corta POSTs en vuelo").isEqualTo("graceful");
        String phase = properties.getProperty("spring.lifecycle.timeout-per-shutdown-phase");
        assertThat(phase).isNotNull();
        // Techo de la petición más lenta (PUT): plazo de 4,5 s + 1,25 s − 0,3 s (docs/16-resiliencia.md §11).
        assertThat(Duration.parse("PT" + phase.toUpperCase(java.util.Locale.ROOT))).isGreaterThan(Duration.ofMillis(5_450));
    }

    @Test void databaseWaitsAreBoundedSoSaturationFailsFast() throws Exception {
        var properties = load();
        assertThat(properties.getProperty("spring.datasource.hikari.connection-timeout")).contains("1000");
        assertThat(properties.getProperty("spring.jpa.properties.jakarta.persistence.query.timeout")).isEqualTo("1000");
        assertThat(properties.getProperty("spring.jdbc.template.query-timeout")).isEqualTo("PT1S");
    }

    @Test void theConnectorDoesNotWaitForeverForARequestBody() throws Exception {
        var properties = load();
        // H13: sin este valor Tomcat espera 20 s por un cuerpo que nunca llega.
        assertThat(Duration.parse("PT" + properties.getProperty("server.tomcat.connection-timeout").toUpperCase(java.util.Locale.ROOT)))
                .isLessThanOrEqualTo(Duration.ofSeconds(5));
    }

    /** Etapa 19 (docs/19-observabilidad.md §1, §3.3, §4.3, §7.1). */
    @Test void observabilityIsStructuredBoundedAndOnItsOwnLocalPort() throws Exception {
        var properties = load();
        assertThat(properties.getProperty("logging.structured.format.console")).isEqualTo("ecs");
        assertThat(properties.getProperty("logging.structured.json.customizer")).endsWith("RedactingJsonCustomizer");
        // Los datos de pasajeros y los parámetros SQL no se registran nunca (se conserva la decisión previa).
        assertThat(properties.getProperty("logging.level.org.hibernate.orm.jdbc.bind")).isEqualTo("OFF");
        assertThat(properties.getProperty("logging.level.org.hibernate.engine.jdbc.spi.SqlExceptionHelper")).isEqualTo("OFF");
        // Puerto de gestión propio y sólo local por omisión: Prometheus no tiene cómo conseguir un JWT, el límite es la red.
        assertThat(properties.getProperty("management.server.port")).contains("9090");
        assertThat(properties.getProperty("management.server.address")).contains("127.0.0.1");
        assertThat(properties.getProperty("management.endpoints.web.exposure.include")).doesNotContain("env", "heapdump", "beans", "configprops");
        assertThat(properties.getProperty("management.metrics.tags.application")).isNotBlank();
        assertThat(properties.getProperty("management.metrics.tags.env")).isNotBlank();
        // Los cubos del histograma de la API cubren el plazo del POST (4 s) y del GET (3 s).
        assertThat(properties.getProperty("management.metrics.distribution.slo.http.server.requests").split(",")).contains("1s", "3s", "4s");
    }

    /** Auditoría O-01: estos loggers escriben cabeceras (la API key del catálogo) o URLs completas cuando se les baja el nivel. */
    @Test void loggersThatDumpHeadersOrConnectionStringsAreNeverConfiguredBelowInfo() throws Exception {
        var properties = load();
        for (String name : properties.stringPropertyNames()) {
            if (!name.startsWith("logging.level.")) continue;
            String logger = name.substring("logging.level.".length());
            if (logger.startsWith("org.apache.hc") || logger.startsWith("org.springframework.web.client") || logger.startsWith("org.flywaydb")
                    || logger.startsWith("com.zaxxer.hikari") || logger.startsWith("org.postgresql") || logger.startsWith("io.lettuce"))
                assertThat(properties.getProperty(name).toUpperCase(java.util.Locale.ROOT)).as(name).isNotIn("DEBUG", "TRACE", "ALL");
        }
    }

    @Test void metricsCanBeScrapedWithoutEnteringTheServer() throws Exception {
        assertThat(load().getProperty("management.endpoints.web.exposure.include").split(",")).contains("metrics", "prometheus");
        // H6: el registro de Prometheus (gratuito) tiene que estar en el classpath para que el endpoint exista.
        assertThat(Class.forName("io.micrometer.prometheusmetrics.PrometheusMeterRegistry")).isNotNull();
    }

    /** Etapa 22: fuera de Kubernetes Spring Boot no publica las sondas por sí mismo; el HEALTHCHECK de la imagen y las plataformas las usan. */
    @Test void healthProbesAreEnabledOutsideKubernetes() throws Exception {
        assertThat(load().getProperty("management.endpoint.health.probes.enabled")).isEqualTo("true");
    }

    /** Etapa 18, tarea 8: los números explícitos de application.properties y los @DefaultValue del código son los mismos. */
    @Test void explicitResilienceValuesAreExactlyTheCodeDefaults() throws Exception {
        var all = load();
        var fromFile = new HashMap<String, Object>();
        all.stringPropertyNames().stream().filter(k -> k.startsWith("reservations.resilience.")).forEach(k -> fromFile.put(k, all.getProperty(k)));
        assertThat(fromFile.size()).as("cada umbral está declarado explícitamente").isGreaterThanOrEqualTo(30);
        var explicit = new Binder(new MapConfigurationPropertySource(fromFile)).bindOrCreate("reservations.resilience", Bindable.of(ResilienceProperties.class));
        var defaults = new Binder(new MapConfigurationPropertySource(new HashMap<>())).bindOrCreate("reservations.resilience", Bindable.of(ResilienceProperties.class));
        assertThat(explicit).isEqualTo(defaults);
        // Timeouts por proveedor: no son parte de ResilienceProperties.
        assertThat(Duration.parse(all.getProperty("reservations.airport-provider.connect-timeout"))).isEqualTo(Duration.ofMillis(500));
        assertThat(Duration.parse(all.getProperty("reservations.airport-provider.read-timeout"))).isEqualTo(Duration.ofSeconds(2));
    }
}
