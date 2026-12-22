package com.example.reservations;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.utility.MountableFile;
import java.nio.file.Path;
import java.time.Duration;
import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Auditoría O-05 (docs/20-auditoria-observabilidad.md): las reglas de alerta se prueban con el {@code promtool} oficial, que viene en la
 * imagen de Prometheus (gratis, sin cuentas). Dos comprobaciones: la sintaxis de ambos archivos de reglas ({@code check rules}) y su
 * comportamiento ({@code test rules}), incluida la primera aparición de un contador creado de forma perezosa por Micrometer.
 * Se omite (no falla) si no hay Docker; en {@code docker-dev.ps1 Test} sí hay.
 */
class AlertRulesPromtoolIT {
    private static final String IMAGE = "prom/prometheus:v3.0.1";

    private String promtool(String... arguments) {
        assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "Docker no está disponible: no se puede ejecutar promtool");
        try (var container = new GenericContainer<>(IMAGE)
                .withCopyFileToContainer(MountableFile.forHostPath(Path.of("docs/ops/observability-alerts.yml")), "/repo/docs/ops/observability-alerts.yml")
                .withCopyFileToContainer(MountableFile.forHostPath(Path.of("docs/ops/resilience-alerts.yml")), "/repo/docs/ops/resilience-alerts.yml")
                .withCopyFileToContainer(MountableFile.forHostPath(Path.of("ops/prometheus/tests/alerts.test.yml")), "/repo/ops/prometheus/tests/alerts.test.yml")
                .withWorkingDirectory("/repo/ops/prometheus/tests")
                .withCreateContainerCmdModifier(cmd -> cmd.withEntrypoint("promtool"))
                .withCommand(arguments)
                .withStartupCheckStrategy(new OneShotStartupCheckStrategy().withTimeout(Duration.ofSeconds(90)))) {
            container.start();   // falla si promtool termina con un código distinto de 0
            return container.getLogs();
        }
    }

    @Test void bothRuleFilesAreSyntacticallyValidPrometheusRules() {
        String output = promtool("check", "rules", "/repo/docs/ops/observability-alerts.yml", "/repo/docs/ops/resilience-alerts.yml");
        assertThat(output).contains("SUCCESS").contains("rules found");
    }

    @Test void theAlertsFireOnTheFirstOccurrenceOfALazilyCreatedCounterAndStaySilentOnOldOrResetOnes() {
        assertThat(promtool("test", "rules", "alerts.test.yml")).contains("SUCCESS");
    }
}
