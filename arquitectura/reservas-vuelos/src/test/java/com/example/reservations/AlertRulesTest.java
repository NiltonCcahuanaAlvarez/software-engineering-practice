package com.example.reservations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.junit.jupiter.api.Test;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

/** El archivo de alertas es parte de la entrega de H6: tiene que ser un YAML válido y completo. */
class AlertRulesTest {
    @Test void everyRuleIsWellFormedAndNamesTheMetricsTheApplicationPublishes() throws Exception {
        JsonNode root = new ObjectMapper(new YAMLFactory()).readTree(new File("docs/ops/resilience-alerts.yml"));
        JsonNode rules = root.path("groups").path(0).path("rules");
        assertThat(rules.size()).isGreaterThanOrEqualTo(10);
        List<String> names = new ArrayList<>();
        for (JsonNode rule : rules) {
            String alert = rule.path("alert").asText();
            names.add(alert);
            assertThat(rule.path("expr").asText()).as(alert).isNotBlank().contains("reservations_");
            assertThat(rule.path("labels").path("severity").asText()).as(alert).isIn("page", "ticket");
            assertThat(rule.path("annotations").path("summary").asText()).as(alert).isNotBlank();
        }
        assertThat(names).doesNotHaveDuplicates().contains("CircuitoAbierto", "CatalogoRechazaLaIntegracion", "OutboxAtrasado", "ConsumidorFallando");
    }
}
