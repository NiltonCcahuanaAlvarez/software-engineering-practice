package com.example.reservations;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Etapa 28: custodia {@code docs/28-diagramas-c4.md}. No renderiza Mermaid (eso se comprobó una vez en un navegador y el documento lo
 * dice): impide que los dos diagramas se desalineen entre sí, que una flecha pierda su etiqueta o su protocolo, que el nivel de
 * contexto muestre piezas internas, que aparezca una dirección de red y que se rompan los enlaces desde el README y los ADR.
 */
class C4DiagramsTest {
    private static final Path DOC = Path.of("docs", "28-diagramas-c4.md");
    private static final Pattern BLOCK = Pattern.compile("```mermaid\\n(.*?)```", Pattern.DOTALL);
    private static final Pattern ELEMENT = Pattern.compile(
            "^\\s*(Person|System|System_Ext|Container|ContainerDb|ContainerQueue)\\((\\w+),\\s*\"([^\"]+)\"(?:,\\s*\"([^\"]*)\")?(?:,\\s*\"([^\"]*)\")?",
            Pattern.MULTILINE);
    private static final Pattern REL = Pattern.compile("^\\s*Rel\\((\\w+),\\s*(\\w+),\\s*\"([^\"]*)\",\\s*\"([^\"]*)\"\\)", Pattern.MULTILINE);
    private static final Pattern ANY_REL = Pattern.compile("^\\s*Rel\\(", Pattern.MULTILINE);
    private static final List<String> PROTOCOLS = List.of("HTTPS", "HTTP", "JDBC", "RESP", "AMQP", "Mensajería asíncrona");
    private static final List<String> LINKED_ADRS = List.of("0002-normalized-relational-model-flyway.md", "0008-external-airport-catalog-adapter.md",
            "0010-cache-public-data-only.md", "0012-jwt-ownership-and-security-boundaries.md", "0013-rabbitmq-events-with-transactional-outbox.md",
            "0015-durable-messaging.md", "0016-resilience-per-dependency-circuit-breaker-retry-fallback.md", "0020-separate-management-port.md");

    private record Element(String kind, String alias, String name, String tech, String description) {}

    private static List<String> blocks() throws IOException {
        List<String> out = new ArrayList<>();
        Matcher m = BLOCK.matcher(Files.readString(DOC));
        while (m.find()) out.add(m.group(1));
        return out;
    }

    private static Map<String, Element> elements(String block) {
        Map<String, Element> out = new LinkedHashMap<>();
        Matcher m = ELEMENT.matcher(block);
        while (m.find()) {
            boolean person = m.group(1).equals("Person") || m.group(1).equals("System") || m.group(1).equals("System_Ext");
            String tech = person ? "" : m.group(4);
            String description = person ? m.group(4) : m.group(5);
            Element e = new Element(m.group(1), m.group(2), m.group(3), tech, description);
            assertThat(out.put(e.alias(), e)).as("alias repetido: " + e.alias()).isNull();
        }
        return out;
    }

    @Test
    void theDocumentHasExactlyOneContextAndOneContainerDiagram() throws Exception {
        List<String> blocks = blocks();
        assertThat(blocks).as("bloques mermaid").hasSize(2);
        assertThat(blocks.get(0)).startsWith("C4Context");
        assertThat(blocks.get(1)).startsWith("C4Container");
    }

    @Test
    void theExternalSystemsAreTheSameInBothDiagramsWithTheSameNameAndRole() throws Exception {
        Map<String, Element> c1 = elements(blocks().get(0));
        Map<String, Element> c2 = elements(blocks().get(1));
        Map<String, Element> ext1 = new LinkedHashMap<>(), ext2 = new LinkedHashMap<>();
        c1.forEach((k, v) -> { if (v.kind().equals("System_Ext")) ext1.put(k, v); });
        c2.forEach((k, v) -> { if (v.kind().equals("System_Ext")) ext2.put(k, v); });
        assertThat(ext1).as("sistemas externos del C1").hasSize(3);
        assertThat(ext2.keySet()).as("el C2 no añade ni quita sistemas externos").isEqualTo(ext1.keySet());
        ext1.forEach((alias, e) -> {
            assertThat(ext2.get(alias).name()).as("nombre de " + alias).isEqualTo(e.name());
            assertThat(ext2.get(alias).description()).as("rol de " + alias).isEqualTo(e.description());
        });
        for (String alias : List.of("pasajero", "operaciones")) {
            assertThat(c2.get(alias)).as("persona " + alias + " en el C2").isNotNull();
            assertThat(c2.get(alias).name()).isEqualTo(c1.get(alias).name());
            assertThat(c2.get(alias).description()).isEqualTo(c1.get(alias).description());
        }
    }

    @Test
    void everyArrowHasALabelAndAProtocolAndTouchesDeclaredElements() throws Exception {
        for (String block : blocks()) {
            Map<String, Element> declared = elements(block);
            int total = 0;
            Matcher any = ANY_REL.matcher(block);
            while (any.find()) total++;
            Matcher m = REL.matcher(block);
            int wellFormed = 0;
            java.util.Set<String> pairs = new java.util.HashSet<>();
            while (m.find()) {
                wellFormed++;
                // Etapa 29 (H1): Mermaid descarta sin avisar una Rel que repite origen y destino; renderizar «sin errores» no lo delata.
                assertThat(pairs.add(m.group(1) + " → " + m.group(2))).as("par origen-destino repetido: " + m.group(1) + " → " + m.group(2)).isTrue();
                assertThat(declared).as("origen " + m.group(1)).containsKey(m.group(1));
                assertThat(declared).as("destino " + m.group(2)).containsKey(m.group(2));
                assertThat(m.group(3)).as("etiqueta de " + m.group(1) + " → " + m.group(2)).isNotBlank();
                assertThat(PROTOCOLS.stream().anyMatch(p -> m.group(4).contains(p)))
                        .as("protocolo «" + m.group(4) + "» de " + m.group(1) + " → " + m.group(2)).isTrue();
            }
            assertThat(wellFormed).as("flechas con etiqueta y protocolo (todas: " + total + ")").isEqualTo(total).isGreaterThanOrEqualTo(5);
        }
    }

    @Test
    void theContextLevelShowsNoInternalPiecesAndTheContainerLevelShowsNoClasses() throws Exception {
        String c1 = blocks().get(0);
        assertThat(c1).doesNotContain("Container(", "ContainerDb(", "ContainerQueue(", "System_Boundary");
        for (String internal : List.of("PostgreSQL", "Redis", "RabbitMQ", "AMQP", "JDBC", "RESP", "Flyway", "Spring"))
            assertThat(c1).as("el C1 no nombra «" + internal + "»").doesNotContain(internal);
        assertThat(blocks().get(1)).doesNotContainPattern("\\b[a-z]+\\.[a-z]+\\.[a-z]+\\.[A-Za-z]+\\b").doesNotContain("infrastructure", "domain.");
    }

    @Test
    void optionalPiecesAreSaidInTheLabelsAndNoRedisOrBrokerIsPresentedAsRequired() throws Exception {
        Map<String, Element> c2 = elements(blocks().get(1));
        assertThat(c2.get("redis").description()).startsWith("Opcional");
        assertThat(c2.get("rabbitmq").description()).startsWith("Opcional");
        Matcher m = REL.matcher(blocks().get(1));
        while (m.find()) {
            String to = m.group(2), from = m.group(1);
            if (List.of("redis", "rabbitmq", "catalogo", "notificaciones").stream().anyMatch(x -> x.equals(to) || x.equals(from)))
                assertThat(m.group(3)).as("la flecha " + from + " → " + to + " dice que es opcional").contains("opcional");
            // Etapa 29 (H2): el catálogo, encendido, puede rechazar una escritura; Redis y el broker no. No se dibujan igual.
            if (to.equals("catalogo")) assertThat(m.group(3)).as("la flecha al catálogo dice que puede rechazar").contains("rechazar");
        }
        Matcher c1 = REL.matcher(blocks().get(0));
        while (c1.find()) if (c1.group(2).equals("catalogo")) assertThat(c1.group(3)).contains("opcional").contains("rechazar");
        // Los estilos: el catálogo no comparte color con lo que nunca rechaza una petición.
        for (String block : blocks()) {
            Matcher style = Pattern.compile("UpdateRelStyle\\((\\w+), (\\w+), \\$textColor=\"(#\\w+)\"").matcher(block);
            Map<String, String> colorByTarget = new LinkedHashMap<>();
            while (style.find()) colorByTarget.put(style.group(2), style.group(3));
            if (colorByTarget.containsKey("catalogo") && colorByTarget.size() > 1)
                colorByTarget.forEach((target, color) -> { if (!target.equals("catalogo")) assertThat(color).as("color de " + target).isNotEqualTo(colorByTarget.get("catalogo")); });
        }
    }

    /** Etapa 29 (H1, H7): quien publica y quien recibe se ven; una sola convención de dirección (la del mensaje). */
    @Test
    void thePublishingAndTheReceivingArrowsAreBothDrawnWithTheMessageDirection() throws Exception {
        Matcher m = REL.matcher(blocks().get(1));
        java.util.Set<String> pairs = new java.util.HashSet<>();
        while (m.find()) pairs.add(m.group(1) + ">" + m.group(2));
        assertThat(pairs).as("publicar, y recibir del broker").contains("app>rabbitmq", "rabbitmq>app", "rabbitmq>notificaciones")
                .as("nadie «consume» hacia el broker: la flecha va con el mensaje").doesNotContain("notificaciones>rabbitmq");
    }

    @Test
    void theManualRenderCheckExistsAndTheDocumentPointsToIt() throws Exception {
        assertThat(Path.of("scripts", "docs", "c4-render-check.html")).exists();
        assertThat(Files.readString(DOC)).contains("scripts/docs/c4-render-check.html");
    }

    @Test
    void noNetworkAddressOrCredentialAppearsInTheDocument() throws Exception {
        String text = Files.readString(DOC);
        assertThat(text).doesNotContainPattern("https?://");
        assertThat(text).as("direcciones IPv4 distintas del loopback")
                .doesNotContainPattern("(?<![\\d.])(?!127\\.0\\.0\\.1)\\d{1,3}(?:\\.\\d{1,3}){3}(?![\\d.])");
        assertThat(text.toLowerCase()).doesNotContain("password", "secret=", "token=", "bearer ");
    }

    @Test
    void theDocumentIsLinkedFromTheReadmeAndFromTheAdrsItIllustratesAndItsLinksResolve() throws Exception {
        assertThat(Files.readString(Path.of("README.md"))).contains("docs/28-diagramas-c4.md");
        for (String adr : LINKED_ADRS)
            assertThat(Files.readString(Path.of("docs", "adr", adr))).as(adr + " enlaza los diagramas").contains("28-diagramas-c4.md");
        List<String> broken = new ArrayList<>();
        Matcher m = Pattern.compile("\\]\\(((?:adr/)?[A-Za-z0-9._-]+\\.md|\\.\\./README\\.md)\\)").matcher(Files.readString(DOC));
        while (m.find()) if (!Files.exists(DOC.getParent().resolve(m.group(1)).normalize())) broken.add(m.group(1));
        assertThat(broken).as("enlaces rotos de docs/28").isEmpty();
    }
}
