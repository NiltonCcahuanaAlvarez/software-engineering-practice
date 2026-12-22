package com.example.reservations;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import static org.assertj.core.api.Assertions.*;

/**
 * Auditoría O-15 (docs/20-auditoria-observabilidad.md): una métrica que ninguna alerta ni tablero lee no responde ninguna pregunta.
 * Toda métrica propia ({@code reservations.*}) del código fuente tiene que aparecer en alguna regla de {@code docs/ops} o en algún
 * panel de {@code ops/grafana}, o estar en la lista de excepciones con el motivo. Añadir una métrica sin consumidor rompe la prueba.
 */
class EveryCustomMetricHasAConsumerTest {
    /** Nombres entre comillas que parecen una métrica pero son prefijos de propiedades de configuración o atributos. */
    private static final Set<String> NOT_METRICS = Set.of("reservations.messaging", "reservations.messaging.", "reservations.messaging.enabled",
            "reservations.resilience", "reservations.security", "reservations.error.code");
    /** Los medidores del outbox se construyen como "reservations.messaging." + nombre (MessagingMetrics). */
    private static final Set<String> BUILT_DYNAMICALLY = Set.of("reservations.messaging.pending", "reservations.messaging.oldest.seconds",
            "reservations.messaging.dispatched", "reservations.messaging.failed", "reservations.messaging.dlq.size", "reservations.messaging.sample.epoch");
    /** Excepciones justificadas: métricas de diagnóstico que se consultan a mano en /actuator/prometheus. Vacía a propósito. */
    private static final Map<String, String> WITHOUT_CONSUMER = Map.of();

    private static String prometheusName(String name) { return name.replace('.', '_'); }

    @Test void everyOwnMetricIsReadByAnAlertOrAPanelOrIsJustifiedHere() throws IOException {
        Set<String> metrics = new TreeSet<>(BUILT_DYNAMICALLY);
        Pattern literal = Pattern.compile("\"(reservations\\.[a-z_.]+)\"");
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Matcher m = literal.matcher(Files.readString(file));
                while (m.find()) if (!NOT_METRICS.contains(m.group(1))) metrics.add(m.group(1));
            }
        }
        StringBuilder consumers = new StringBuilder();
        for (String dir : new String[]{"docs/ops", "ops/grafana"}) {
            try (Stream<Path> files = Files.walk(Path.of(dir))) {
                for (Path file : files.filter(f -> f.toString().endsWith(".yml") || f.toString().endsWith(".json")).toList()) consumers.append(Files.readString(file)).append('\n');
            }
        }
        var orphans = new TreeSet<String>();
        for (String metric : metrics) if (!consumers.toString().contains(prometheusName(metric)) && !WITHOUT_CONSUMER.containsKey(metric)) orphans.add(metric);
        assertThat(metrics).as("se encontraron las métricas propias").hasSizeGreaterThan(30);
        assertThat(orphans).as("métricas sin ninguna alerta ni panel que las lea (añadir un consumidor o justificarla en WITHOUT_CONSUMER)").isEmpty();
        assertThat(WITHOUT_CONSUMER.keySet()).as("las excepciones deben seguir existiendo").isSubsetOf(metrics);
    }
}
