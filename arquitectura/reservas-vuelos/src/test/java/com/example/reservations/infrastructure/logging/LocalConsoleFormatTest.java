package com.example.reservations.infrastructure.logging;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.PatternLayout;
import ch.qos.logback.classic.spi.LoggingEvent;
import org.junit.jupiter.api.Test;
import org.slf4j.event.KeyValuePair;
import java.io.InputStream;
import java.util.Map;
import java.util.Properties;
import static org.assertj.core.api.Assertions.*;

/**
 * Etapa 21: el perfil {@code local} deja una consola LEGIBLE (una línea con la hora, el nivel, la correlación y los campos) y cualquier otro
 * perfil sigue emitiendo JSON ECS. Se prueba el patrón real de {@code application-local.properties} con Logback, sin arrancar el contexto
 * (el registro se inicializa una sola vez por JVM y no se puede fijar el perfil en una prueba de contexto compartida).
 */
class LocalConsoleFormatTest {
    private static Properties load(String resource) throws Exception {
        var properties = new Properties();
        try (InputStream in = LocalConsoleFormatTest.class.getResourceAsStream(resource)) { properties.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)); }
        return properties;
    }

    @Test void theLocalProfileTurnsTheJsonConsoleOffAndTheDefaultKeepsItOn() throws Exception {
        assertThat(load("/application.properties").getProperty("logging.structured.format.console")).isEqualTo("ecs");
        assertThat(load("/application-local.properties").getProperty("logging.structured.format.console")).as("vacío: sin formato estructurado").isEmpty();
        assertThat(load("/application-local.properties").getProperty("logging.structured.format.file")).as("el JSON sigue yendo al archivo").isEqualTo("ecs");
        assertThat(load("/application-prod.properties").getProperty("logging.structured.format.console")).as("producción no lo toca: hereda el JSON").isNull();
    }

    @Test void theLocalPatternPrintsTheCorrelationAndEveryFieldOnOneReadableLine() throws Exception {
        var context = new LoggerContext();
        context.setMDCAdapter(new ch.qos.logback.classic.util.LogbackMDCAdapter());
        var layout = new PatternLayout();
        layout.setContext(context);
        layout.setPattern(load("/application-local.properties").getProperty("logging.pattern.console"));
        layout.start();
        var event = new LoggingEvent("x", context.getLogger("http.access"), Level.INFO, "Petición atendida", null, null);
        event.setMDCPropertyMap(Map.of("correlationId", "0b8e1c7a-5d3f-4a8e-9b21-7c6d5e4f3a21"));
        event.addKeyValuePair(new KeyValuePair("event", "http.request"));
        event.addKeyValuePair(new KeyValuePair("route", "/api/v1/reservas"));
        event.addKeyValuePair(new KeyValuePair("duration_ms", 412));
        String line = layout.doLayout(event);
        assertThat(line).contains("INFO", "[0b8e1c7a-5d3f-4a8e-9b21-7c6d5e4f3a21]", "http.access", "Petición atendida event=")
                .contains("event=\"http.request\"").contains("route=\"/api/v1/reservas\"").contains("duration_ms=\"412\"");
        assertThat(line.strip().lines().count()).as("una sola línea").isEqualTo(1);

        var noJob = new LoggingEvent("x", context.getLogger("org.hibernate"), Level.INFO, "arranque", null, null);
        assertThat(layout.doLayout(noJob)).as("sin correlación se escribe none").contains("[none]");
    }
}
