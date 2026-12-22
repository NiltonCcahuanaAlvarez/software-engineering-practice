package com.example.reservations;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Etapa 23, hallazgo H1: en un .dockerignore un patrón sin prefijo {@code **}{@code /} sólo vale en la raíz del contexto. Con
 * señuelos anidados (src/main/resources/k.p12, .../.env, id_rsa...) entraron 13 de 13. Este test no ejecuta Docker: custodia la
 * forma del archivo. La prueba con señuelos reales está en docs/23 §2.
 */
class DockerignoreTest {
    private static final Path FILE = Path.of(".dockerignore");

    private static List<String> rules() throws Exception {
        return Files.readAllLines(FILE).stream().map(String::strip).filter(line -> !line.isEmpty() && !line.startsWith("#")).toList();
    }

    @Test
    void everySecretPatternAppliesAtAnyDepth() throws Exception {
        var rules = rules();
        for (var pattern : List.of("**/.env", "**/.env.*", "**/*.p12", "**/*.pfx", "**/*.jks", "**/*.keystore", "**/*.pem", "**/*.key",
                "**/*.crt", "**/id_rsa*", "**/credentials*.json", "**/service-account*.json", "**/*.log", "**/*.hprof", "**/secrets/"))
            assertThat(rules).as("patrón de secretos con **/ : " + pattern).contains(pattern);
    }

    @Test
    void noSecretLikePatternIsRootOnly() throws Exception {
        // Un patrón "*.ext" o ".env*" sin **/ delante excluiría sólo la raíz. Las únicas con comodín que no empiezan por **/ son rutas fijas.
        var rootOnlyAllowed = List.of("docs/*", "docs/api/*", "compose.*.yaml");
        var offenders = rules().stream().filter(rule -> !rule.startsWith("!") && !rule.startsWith("**/"))
                .filter(rule -> rule.contains("*") && !rootOnlyAllowed.contains(rule)).toList();
        assertThat(offenders).as("patrones con comodín que sólo valen en la raíz").isEmpty();
    }

    @Test
    void theOpenApiContractTheBuildNeedsIsReIncluded() throws Exception {
        // El pom copia docs/api/openapi.yaml al classpath (/contracts/openapi.yaml): sin esta excepción la imagen no compila.
        assertThat(rules()).contains("docs/*", "!docs/api/", "docs/api/*", "!docs/api/openapi.yaml");
        assertThat(Files.readString(Path.of("pom.xml"))).contains("docs/api").contains("openapi.yaml");
    }

    @Test
    void envExampleStaysAndNothingElseFromTheTestTreeIsNeeded() throws Exception {
        assertThat(rules()).contains("!**/.env.example", "src/test/");
    }
}
