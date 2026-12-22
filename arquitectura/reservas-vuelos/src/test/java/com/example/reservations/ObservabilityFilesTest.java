package com.example.reservations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.junit.jupiter.api.Test;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import static org.assertj.core.api.Assertions.*;

/**
 * Los archivos de la etapa 19 (docs/19-observabilidad.md §6 y §7) son parte de la entrega: alertas, compose, Prometheus,
 * Grafana y Alloy tienen que ser válidos y respetar las restricciones de diseño (gratis, local, nada publicado hacia afuera).
 * Se validan estructuralmente; que Prometheus alcance el puerto de gestión desde Docker se comprueba levantando el perfil.
 */
class ObservabilityFilesTest {
    private final ObjectMapper yaml = new ObjectMapper(new YAMLFactory());

    @Test void everyObservabilityAlertNamesItsImpactAndTheActionOfWhoReceivesIt() throws Exception {
        JsonNode rules = yaml.readTree(new File("docs/ops/observability-alerts.yml")).path("groups").path(0).path("rules");
        List<String> names = new ArrayList<>();
        for (JsonNode rule : rules) {
            String alert = rule.path("alert").asText();
            names.add(alert);
            assertThat(rule.path("expr").asText()).as(alert).isNotBlank();
            assertThat(rule.path("labels").path("severity").asText()).as(alert).isIn("page", "ticket");
            for (String field : List.of("summary", "impact", "action")) assertThat(rule.path("annotations").path(field).asText()).as(alert + "." + field).isNotBlank();
        }
        assertThat(names).doesNotHaveDuplicates().containsExactlyInAnyOrder("InstanciaCaida", "ErroresEnEscrituras", "ErrorInterno500",
                "LatenciaDelPostAlta", "IdPNoDisponible", "AutenticacionAnomala",
                // Etapa 20 (O-07): lo que antes podía romperse sin que nadie se enterara
                "MuestraDeMensajeriaVieja", "MensajesEnRevisionManual", "MensajeEnCuarentena", "MensajeVenenoso", "JwksSinRefrescar", "SaludDeBaseDeDatos");
        // Despiertan a alguien sólo las que dejan al usuario sin servicio ahora (docs/19 §6).
        for (JsonNode rule : rules) {
            if (Set.of("InstanciaCaida", "ErroresEnEscrituras", "IdPNoDisponible", "SaludDeBaseDeDatos").contains(rule.path("alert").asText()))
                assertThat(rule.path("labels").path("severity").asText()).isEqualTo("page");
            else assertThat(rule.path("labels").path("severity").asText()).isEqualTo("ticket");
        }
        // Los nombres de alerta no se repiten entre los dos archivos que Prometheus carga juntos.
        JsonNode resilience = yaml.readTree(new File("docs/ops/resilience-alerts.yml")).path("groups").path(0).path("rules");
        for (JsonNode rule : resilience) assertThat(names).doesNotContain(rule.path("alert").asText());
    }

    @Test void composeKeepsEverythingNewOptInLocalAndPinned() throws Exception {
        JsonNode services = yaml.readTree(new File("compose.yaml")).path("services");
        for (String name : List.of("prometheus", "grafana", "loki", "alloy")) {
            JsonNode service = services.path(name);
            assertThat(service.isMissingNode()).as(name).isFalse();
            assertThat(service.path("profiles").size()).as(name + " va en un perfil: no arranca con el entorno básico").isEqualTo(1);
            String image = service.path("image").asText();
            assertThat(image).as(name).contains(":").doesNotEndWith(":latest");
            for (JsonNode port : service.path("ports")) assertThat(port.asText()).as(name + " no se publica fuera de este equipo").startsWith("127.0.0.1:");
        }
        assertThat(services.path("prometheus").path("profiles").get(0).asText()).isEqualTo("observability");
        assertThat(services.path("grafana").path("profiles").get(0).asText()).isEqualTo("observability");
        assertThat(services.path("loki").path("profiles").get(0).asText()).isEqualTo("observability-logs");
        assertThat(services.path("alloy").path("profiles").get(0).asText()).isEqualTo("observability-logs");
        assertThat(services.path("grafana").path("environment").path("GF_AUTH_ANONYMOUS_ENABLED").asText()).isEqualTo("false");
        // Los servicios de antes siguen sin cambios de perfil: postgres es el único que arranca siempre.
        assertThat(services.path("postgres").path("profiles").isMissingNode()).isTrue();
    }

    @Test void prometheusScrapesTheManagementPortAndLoadsBothRuleFiles() throws Exception {
        JsonNode config = yaml.readTree(new File("ops/prometheus/prometheus.yml"));
        JsonNode job = config.path("scrape_configs").path(0);
        assertThat(job.path("job_name").asText()).isEqualTo("reservations");
        assertThat(job.path("metrics_path").asText()).isEqualTo("/actuator/prometheus");
        assertThat(job.path("static_configs").path(0).path("targets").path(0).asText()).isEqualTo("host.docker.internal:9090");
        assertThat(config.path("rule_files").path(0).asText()).isEqualTo("/etc/prometheus/rules/*.yml");
        // Las pruebas de las reglas (promtool) no se cargan como reglas: viven fuera de la carpeta montada.
        assertThat(Files.exists(Path.of("ops/prometheus/tests/alerts.test.yml"))).isTrue();
        // La carpeta montada como reglas contiene exactamente los dos archivos de reglas.
        try (var files = Files.list(Path.of("docs/ops"))) {
            assertThat(files.map(f -> f.getFileName().toString()).filter(n -> n.endsWith(".yml")).toList())
                    .containsExactlyInAnyOrder("resilience-alerts.yml", "observability-alerts.yml");
        }
    }

    @Test void theDashboardIsValidJsonAndOnlyUsesProvisionedDatasourcesAndKnownMetrics() throws Exception {
        JsonNode dashboard = new ObjectMapper().readTree(new File("ops/grafana/dashboards/reservations.json"));
        assertThat(dashboard.path("uid").asText()).isNotBlank();
        Set<String> datasources = Set.of("prometheus", "loki");
        int expressions = 0;
        for (JsonNode panel : dashboard.path("panels")) {
            if (panel.path("type").asText().equals("row")) continue;
            assertThat(datasources).as(panel.path("title").asText()).contains(panel.path("datasource").path("uid").asText());
            for (JsonNode target : panel.path("targets")) {
                String expr = target.path("expr").asText();
                assertThat(expr).isNotBlank();
                expressions++;
                // Ninguna consulta agrupa por un identificador de negocio.
                assertThat(expr).doesNotContain("reservationId", "correlationId", "actorRef");
            }
        }
        assertThat(expressions).isGreaterThanOrEqualTo(15);
        JsonNode sources = yaml.readTree(new File("ops/grafana/provisioning/datasources/datasources.yml")).path("datasources");
        List<String> provisioned = new ArrayList<>();
        sources.forEach(d -> provisioned.add(d.path("uid").asText()));
        assertThat(provisioned).containsExactlyInAnyOrderElementsOf(datasources);
    }

    @Test void alloyPromotesOnlyTheLevelToALabel() throws Exception {
        String config = Files.readString(Path.of("ops/alloy/config.alloy"));
        assertThat(config).contains("stage.labels").contains("level = \"\"").doesNotContain("correlationId = ");
    }

    @Test void localProfileWritesTheJsonFileThatAlloyReadsAndLogsAreIgnoredByGit() throws Exception {
        String local = Files.readString(Path.of("src/main/resources/application-local.properties"));
        assertThat(local).contains("logging.structured.format.file=ecs").contains("logging.file.name=logs/reservations.json");
        assertThat(Files.readString(Path.of(".gitignore"))).contains("logs/");
    }
}
