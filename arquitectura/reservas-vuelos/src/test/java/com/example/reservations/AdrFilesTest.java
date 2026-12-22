package com.example.reservations;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Etapa 26: custodia el formato de los registros de decisiones (docs/adr/README.md). No juzga el contenido: comprueba que cada ADR
 * tenga la estructura Nygard con los metadatos y las alternativas, que figure en el índice, que sus enlaces a otros ADR existan y que
 * no lleve nada con forma de secreto. Los ADR 0010, 0012 y 0015 son anteriores al formato y sólo se comprueban en lo que les aplica. Etapa 27: también la coherencia entre el Estado de cada ADR, el índice y los reemplazos mutuos.
 */
class AdrFilesTest {
    private static final Path DIR = Path.of("docs", "adr");
    private static final Pattern NAME = Pattern.compile("^(\\d{4})-[a-z0-9]+(?:-[a-z0-9]+)*\\.md$");
    private static final Pattern LINK = Pattern.compile("\\]\\((\\d{4}-[a-z0-9-]+\\.md)\\)");
    private static final List<String> REQUIRED_META = List.of("**Estado:**", "**Fecha de la decisión:**", "**Redactado:**",
            "**Etapa de origen:**", "**Documentos:**", "**Relacionados:**", "**Custodia:**");
    private static final List<Pattern> SECRET_SHAPES = List.of(
            Pattern.compile("eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{5,}"),
            Pattern.compile("-----BEGIN [A-Z ]*PRIVATE KEY-----"),
            Pattern.compile("AKIA[0-9A-Z]{16}"),
            Pattern.compile("gh[pousr]_[A-Za-z0-9]{20,}"),
            Pattern.compile("(?i)bearer\\s+[A-Za-z0-9._~+/=-]{30,}"));

    private static List<Path> adrs() throws IOException {
        try (Stream<Path> files = Files.list(DIR)) {
            return files.filter(p -> NAME.matcher(p.getFileName().toString()).matches()).sorted().toList();
        }
    }

    /** La línea de estado: «- **Estado:**» en el formato nuevo, «Fecha: …. Estado: …» en los tres ADR anteriores al formato. */
    private static String status(Path adr) throws IOException {
        return Files.readAllLines(adr).stream().limit(6).filter(l -> l.startsWith("- **Estado:**") || l.contains(" Estado: ")).findFirst().orElse("");
    }

    private static boolean newFormat(Path adr) throws IOException {
        return Files.readString(adr).contains("- **Estado:**");
    }

    @Test
    void numbersAreUniqueAndTheTitleMatchesTheFileName() throws Exception {
        Set<String> seen = new HashSet<>();
        for (Path adr : adrs()) {
            Matcher m = NAME.matcher(adr.getFileName().toString());
            assertThat(m.matches()).isTrue();
            String number = m.group(1);
            assertThat(seen.add(number)).as("número repetido: " + number).isTrue();
            String title = Files.readAllLines(adr).get(0);
            assertThat(title).as("el título de " + adr.getFileName()).startsWith("# ADR " + number + " — ");
        }
        assertThat(seen).as("hay ADR").hasSizeGreaterThanOrEqualTo(24);
    }

    @Test
    void everyAdrIsInTheIndex() throws Exception {
        String index = Files.readString(DIR.resolve("README.md"));
        List<String> missing = new ArrayList<>();
        for (Path adr : adrs()) if (!index.contains("](" + adr.getFileName() + ")")) missing.add(adr.getFileName().toString());
        assertThat(missing).as("ADR que faltan en docs/adr/README.md").isEmpty();
    }

    @Test
    void everyNewFormatAdrHasTheNygardSectionsMetadataAndAlternatives() throws Exception {
        int checked = 0;
        for (Path adr : adrs()) {
            if (!newFormat(adr)) continue;
            checked++;
            String text = Files.readString(adr);
            String name = adr.getFileName().toString();
            for (String section : List.of("\n## Contexto\n", "\n## Decisión\n", "\n### Alternativas descartadas\n", "\n## Consecuencias\n"))
                assertThat(text).as(name + " debe tener la sección " + section.strip()).contains(section);
            for (String meta : REQUIRED_META) assertThat(text).as(name + " debe tener el metadato " + meta).contains("- " + meta);
            assertThat(text).as(name + ": las consecuencias se dicen en los dos sentidos").contains("**Mejora**").contains("**Empeora");
            assertThat(text).as(name + ": una tabla de alternativas con su condición de revisión").contains("| Alternativa |").contains("Qué la volvería a poner sobre la mesa");
        }
        assertThat(checked).as("ADR con el formato nuevo").isGreaterThanOrEqualTo(21);
    }

    @Test
    void linksBetweenAdrsPointToExistingFiles() throws Exception {
        List<Path> files = new ArrayList<>(adrs());
        files.add(DIR.resolve("README.md"));
        files.add(DIR.resolve("alternativas-descartadas.md"));
        List<String> broken = new ArrayList<>();
        for (Path file : files) {
            Matcher m = LINK.matcher(Files.readString(file));
            while (m.find()) if (!Files.exists(DIR.resolve(m.group(1)))) broken.add(file.getFileName() + " → " + m.group(1));
        }
        assertThat(broken).as("enlaces rotos").isEmpty();
    }

    /** Etapa 27 (H1, H2): el índice no puede decir menos que el propio ADR sobre qué reemplaza o qué lo reemplaza. */
    @Test
    void theIndexRowCitesEveryAdrThatTheStatusLineOfTheAdrCites() throws Exception {
        List<String> index = Files.readAllLines(DIR.resolve("README.md"));
        Pattern ref = Pattern.compile("\\b(\\d{4})\\b");
        List<String> mismatches = new ArrayList<>();
        for (Path adr : adrs()) {
            String name = adr.getFileName().toString();
            String own = name.substring(0, 4);
            String status = status(adr);
            String row = index.stream().filter(l -> l.startsWith("| [" + own + "](")).findFirst().orElse(null);
            assertThat(row).as("fila del índice de " + name).isNotNull();
            Matcher m = ref.matcher(status);
            while (m.find()) {
                String cited = m.group(1);
                if (!cited.equals(own) && !row.contains(cited)) mismatches.add(name + " cita " + cited + " en su Estado y el índice no");
            }
        }
        assertThat(mismatches).as("Estado del ADR frente a su fila del índice").isEmpty();
    }

    /** Etapa 27 (H15): una cita «archivo:línea» o «línea N» envejece con la primera edición; se cita el nombre de la propiedad o del método. */
    @Test
    void noAdrCitesLineNumbers() throws Exception {
        Pattern lineCite = Pattern.compile("\\.(?:java|properties|ya?ml|xml|md|sh):\\d+|\\b[Ll][íi]neas? \\d+|\\bL\\d{2,}\\b");
        List<String> found = new ArrayList<>();
        for (Path adr : adrs()) {
            Matcher m = lineCite.matcher(Files.readString(adr));
            while (m.find()) found.add(adr.getFileName() + " ~ " + m.group());
        }
        assertThat(found).as("citas por número de línea").isEmpty();
    }

    /** Etapa 27 (H2): lo que cada ADR dice que lo relaciona con otro debe ser mutuo en los reemplazos declarados en «Estado». */
    @Test
    void aReplacementDeclaredInOneAdrIsMentionedInTheAdrItReplaces() throws Exception {
        Pattern replaces = Pattern.compile("[Rr]eemplaza(?: en parte)? a ([^(]*?)(?:\\(|:|$| y la |, y )");
        Pattern num = Pattern.compile("\\b(\\d{4})\\b");
        List<String> missing = new ArrayList<>();
        for (Path adr : adrs()) {
            String own = adr.getFileName().toString().substring(0, 4);
            String status = status(adr);
            Matcher r = replaces.matcher(status);
            while (r.find()) {
                Matcher n = num.matcher(r.group(1));
                while (n.find()) {
                    String target = n.group(1);
                    Path targetFile;
                    try (Stream<Path> files = Files.list(DIR)) {
                        targetFile = files.filter(p -> p.getFileName().toString().startsWith(target + "-")).findFirst().orElse(null);
                    }
                    if (targetFile == null) { missing.add(adr.getFileName() + " reemplaza a " + target + " que no existe"); continue; }
                    String targetStatus = status(targetFile);
                    if (!targetStatus.contains(own)) missing.add(adr.getFileName() + " reemplaza a " + target + " pero el Estado de " + target + " no lo dice");
                }
            }
        }
        assertThat(missing).as("reemplazos que sólo constan de un lado").isEmpty();
    }

    @Test
    void noAdrCarriesAnythingShapedLikeASecret() throws Exception {
        List<String> found = new ArrayList<>();
        List<Path> files = new ArrayList<>(adrs());
        files.add(DIR.resolve("README.md"));
        files.add(DIR.resolve("alternativas-descartadas.md"));
        for (Path file : files) {
            String text = Files.readString(file);
            for (Pattern shape : SECRET_SHAPES) if (shape.matcher(text).find()) found.add(file.getFileName() + " ~ " + shape.pattern());
        }
        assertThat(found).as("formas de secreto en los ADR").isEmpty();
    }
}
