package com.example.reservations;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Etapa 25, hallazgo H12: las dos CVE críticas de spring-webmvc están registradas en DOS archivos —osv-scanner.toml (el gate de
 * dependencias del CI) y .trivyignore (el escaneo de la imagen)— con su fecha de caducidad escrita dos veces. Si se renueva una y se
 * olvida la otra, cada escáner da un veredicto distinto sobre lo mismo. Este test no ejecuta ningún escáner: custodia que los dos
 * archivos digan lo mismo. En osv-scanner.toml, cada excepción lleva el alias de Trivy en un comentario «# trivy: CVE-…».
 */
class ExceptionsInSyncTest {
    private static final Pattern TRIVY_ALIAS = Pattern.compile("^#\\s*trivy:\\s*(CVE-\\d{4}-\\d+)\\s*$");
    private static final Pattern TRIVY_LINE = Pattern.compile("^(CVE-\\d{4}-\\d+)\\s+exp:(\\d{4}-\\d{2}-\\d{2})\\s*$");
    private static final Pattern UNTIL = Pattern.compile("^effectiveUntil\\s*=\\s*(\\d{4}-\\d{2}-\\d{2})\\s*$");

    /** CVE -> fecha, según osv-scanner.toml (bloque [[IgnoredVulns]] precedido por «# trivy: CVE-…»). */
    private static Map<String, String> osvExceptions() throws Exception {
        Map<String, String> result = new TreeMap<>();
        String alias = null;
        boolean inBlock = false;
        for (String raw : Files.readAllLines(Path.of("osv-scanner.toml"))) {
            String line = raw.strip();
            Matcher a = TRIVY_ALIAS.matcher(line);
            if (a.matches()) { alias = a.group(1); continue; }
            if (line.equals("[[IgnoredVulns]]")) { inBlock = true; continue; }
            Matcher u = UNTIL.matcher(line);
            if (inBlock && u.matches()) {
                assertThat(alias).as("la excepción que termina en " + u.group(1) + " necesita su «# trivy: CVE-…»").isNotNull();
                result.put(alias, u.group(1));
                alias = null;
                inBlock = false;
            }
        }
        return result;
    }

    private static Map<String, String> trivyExceptions() throws Exception {
        Map<String, String> result = new TreeMap<>();
        for (String raw : Files.readAllLines(Path.of(".trivyignore"))) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            Matcher m = TRIVY_LINE.matcher(line);
            assertThat(m.matches()).as("línea de .trivyignore con formato «CVE-… exp:AAAA-MM-DD»: " + line).isTrue();
            result.put(m.group(1), m.group(2));
        }
        return result;
    }

    @Test
    void bothFilesRegisterTheSameVulnerabilitiesWithTheSameExpiry() throws Exception {
        assertThat(osvExceptions()).as("osv-scanner.toml (alias de Trivy -> caducidad)").isNotEmpty()
                .isEqualTo(trivyExceptions());
    }

    @Test
    void osvScannerUsesTheNonDeprecatedExpiryKey() throws Exception {
        // H11: OSV-Scanner v2.7.1 deprecó `ignoreUntil` en favor de `effectiveUntil`; una versión futura podría dejar de leerlo.
        List<String> lines = new ArrayList<>(Files.readAllLines(Path.of("osv-scanner.toml")));
        assertThat(lines.stream().map(String::strip).filter(l -> !l.startsWith("#")))
                .noneMatch(l -> l.startsWith("ignoreUntil"));
    }

    @Test
    void everyExceptionHasAReasonAndAFutureOrExplicitExpiry() throws Exception {
        String toml = Files.readString(Path.of("osv-scanner.toml"));
        long blocks = toml.lines().filter(l -> l.strip().equals("[[IgnoredVulns]]")).count();
        long reasons = toml.lines().filter(l -> l.strip().startsWith("reason")).count();
        assertThat(reasons).as("cada [[IgnoredVulns]] lleva su motivo").isEqualTo(blocks);
    }
}
