package com.example.reservations;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import static org.assertj.core.api.Assertions.*;

/**
 * docs/19-observabilidad.md §1.5 y §3: el esquema del log se hace cumplir sobre el código fuente. Sin un catálogo cerrado de
 * {@code event} los nombres se multiplican, y un {@code actorRef} o {@code correlationId} repetido como par clave-valor hace
 * que el formateador ECS lance "Duplicate nested pairs" y pierda el registro entero (medido).
 */
class StructuredLogShapeTest {
    /** Catálogo cerrado de eventos (docs/19 §1.5). Añadir uno exige añadirlo aquí y en el documento. */
    static final Set<String> EVENTS = Set.of("http.request", "security.rejected", "reservation.created", "reservation.modified",
            "reservation.cancelled", "reservation.replayed", "dependency.call", "circuit.transition", "degraded.response",
            "messaging.publish", "messaging.consume", "messaging.deliver", "messaging.dead", "messaging.poisoned",
            "messaging.unroutable", "messaging.rejected", "error.unexpected", "request.deadline", "task.failed", "app.started", "app.stopping");
    private static final Path MAIN = Path.of("src/main/java");
    private static final Pattern MDC_USE = Pattern.compile("import org\\.slf4j\\.MDC|\\bMDC\\.(?:get|put|remove|clear)");

    private static List<Path> sources() throws IOException {
        try (Stream<Path> files = Files.walk(MAIN)) { return files.filter(f -> f.toString().endsWith(".java")).toList(); }
    }
    private static String read(Path file) {
        try { return Files.readString(file); } catch (IOException e) { throw new IllegalStateException(e); }
    }

    @Test void everyEventNameIsInTheClosedCatalog() throws IOException {
        var found = new ArrayList<String>();
        // addKeyValue("event", "x")  y  ThrottledLog.log(Level.X, "clave", "x", "mensaje", ...)
        Pattern direct = Pattern.compile("addKeyValue\\(\"event\",\\s*\"([^\"]+)\"\\)");
        Pattern throttled = Pattern.compile("\\.log\\((?:org\\.slf4j\\.event\\.)?Level\\.\\w+,\\s*[^,]+,\\s*\"([a-z.]+)\"");
        for (Path file : sources()) {
            String text = read(file);
            for (Pattern pattern : List.of(direct, throttled)) {
                Matcher m = pattern.matcher(text);
                while (m.find()) found.add(file.getFileName() + " -> " + m.group(1));
            }
        }
        assertThat(found).as("se encontraron registros estructurados").isNotEmpty();
        assertThat(found).allSatisfy(entry -> assertThat(EVENTS).as(entry).contains(entry.substring(entry.indexOf("-> ") + 3)));
    }

    @Test void noClassicInterpolatedLogCallsRemain() throws IOException {
        // log.warn("... {}", x) o log.info("..." + x): el dato debe ir en un campo, no dentro del mensaje.
        Pattern classic = Pattern.compile("\\b(?:log|logger|LOG|LOGGER|AUDIT|ACCESS|CIRCUITS|CONFIG)\\.(?:warn|info|error|debug|trace)\\(");
        var offenders = new ArrayList<String>();
        for (Path file : sources()) {
            if (classic.matcher(read(file)).find()) offenders.add(file.toString());
        }
        assertThat(offenders).isEmpty();
    }

    @Test void actorRefAndCorrelationIdTravelOnlyThroughTheMdc() throws IOException {
        var offenders = new ArrayList<String>();
        for (Path file : sources()) {
            String text = read(file);
            if (text.contains("addKeyValue(\"actorRef\"") || text.contains("addKeyValue(\"correlationId\"")) offenders.add(file.toString());
        }
        assertThat(offenders).as("un nombre repetido entre MDC y pares clave-valor pierde el registro entero").isEmpty();
    }

    @Test void noLogStatementWritesAnExceptionMessageOrAttachesAThrowable() throws IOException {
        // Un getMessage() en un campo, o setCause(...), escribiría SQL, URLs o datos en error.message (docs/19 §3.3).
        Pattern leak = Pattern.compile("addKeyValue\\([^;]*getMessage\\(\\)|\\.setCause\\(|\\.log\\([^;]*,\\s*(?:ex|e|error|failure|cause)\\s*\\)");
        var offenders = new ArrayList<String>();
        for (Path file : sources()) {
            if (leak.matcher(read(file)).find()) offenders.add(file.toString());
        }
        assertThat(offenders).isEmpty();
    }

    @Test void theApplicationLayerNeverTouchesTheMdcDirectly() throws IOException {
        var offenders = new ArrayList<String>();
        for (Path file : sources()) {
            String path = file.toString().replace('\\', '/');
            if ((path.contains("/domain/") || path.contains("/application/")) && MDC_USE.matcher(read(file)).find()) offenders.add(path);
        }
        assertThat(offenders).isEmpty();
    }
}
