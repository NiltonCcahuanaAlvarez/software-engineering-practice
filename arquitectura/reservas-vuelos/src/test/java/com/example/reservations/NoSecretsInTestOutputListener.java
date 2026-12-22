package com.example.reservations;

import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Verificación AUTOMÁTICA de que ninguna contraseña, token, clave ni dato personal aparece en la salida de la suite (docs/21, etapa 21).
 * Antes era una inspección manual con {@code grep} sobre el log del build; ahora es parte del build.
 *
 * <p>Se registra por {@code ServiceLoader} (META-INF/services) y se aplica a toda ejecución de JUnit Platform: {@code mvn test} y
 * {@code mvn verify} (cada JVM de Surefire y de Failsafe). Copia {@code System.out} y {@code System.err} a un búfer, sin alterarlos, y al
 * cerrar la sesión busca:
 * <ul>
 *   <li><b>formas</b>: JWT, cabecera {@code Bearer}, email;</li>
 *   <li><b>valores conocidos</b>: las credenciales de las variables de entorno de la ejecución (nombre con PASSWORD, SECRET, TOKEN, KEY) y
 *       los canarios que las pruebas siembran a propósito (nombres y claves de prueba).</li>
 * </ul>
 * Si encuentra algo, falla la sesión con la <i>categoría</i> y el desplazamiento, nunca con el valor. Se apaga con
 * {@code -Dnosecrets.scan=false} (para depurar una prueba que imprime a propósito).
 */
public final class NoSecretsInTestOutputListener implements LauncherSessionListener {
    /** Valores que las pruebas siembran para demostrar que NO salen: si salen, falla la sesión. */
    static final List<String> CANARIES = List.of("CANARIO-NOMBRE", "CANARIO-APELLIDO", "CANARIO-SSL-PASSWORD", "SUPER-SECRET-KEY", "Pérez", "Díaz");
    private static final Map<String, Pattern> SHAPES = new LinkedHashMap<>();
    static {
        SHAPES.put("JWT", Pattern.compile("eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{5,}"));
        SHAPES.put("cabecera Bearer", Pattern.compile("(?i)bearer\\s+[A-Za-z0-9._~+/=-]{20,}"));
        SHAPES.put("email", Pattern.compile("[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+"));
    }

    private final ByteArrayOutputStream captured = new ByteArrayOutputStream();
    private PrintStream originalOut, originalErr;
    private boolean active;

    /** Copia lo que se escribe a dos destinos; el original sigue recibiendo todo tal cual. */
    private static final class Tee extends OutputStream {
        private final OutputStream first, second;
        Tee(OutputStream first, OutputStream second) { this.first = first; this.second = second; }
        @Override public void write(int b) throws IOException { first.write(b); synchronized (second) { second.write(b); } }
        @Override public void write(byte[] b, int off, int len) throws IOException { first.write(b, off, len); synchronized (second) { second.write(b, off, len); } }
        @Override public void flush() throws IOException { first.flush(); }
    }

    @Override public void launcherSessionOpened(LauncherSession session) {
        active = !"false".equalsIgnoreCase(System.getProperty("nosecrets.scan"));
        if (!active) return;
        originalOut = System.out; originalErr = System.err;
        System.setOut(new PrintStream(new Tee(originalOut, captured), true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(new Tee(originalErr, captured), true, StandardCharsets.UTF_8));
    }

    @Override public void launcherSessionClosed(LauncherSession session) {
        if (!active) return;
        System.out.flush(); System.err.flush();
        System.setOut(originalOut); System.setErr(originalErr);
        List<String> findings = scan(captured.toString(StandardCharsets.UTF_8), knownSecrets());
        if (!findings.isEmpty()) {
            throw new AssertionError("La salida de la suite contiene datos que nunca deben escribirse (" + findings.size() + " hallazgos): "
                    + String.join("; ", findings.subList(0, Math.min(10, findings.size()))));
        }
    }

    /** Valores de las variables de entorno que parecen credenciales (nombre con PASSWORD, SECRET, TOKEN o KEY). */
    static List<String> knownSecrets() {
        var found = new ArrayList<String>(CANARIES);
        System.getenv().forEach((name, value) -> {
            String upper = name.toUpperCase(java.util.Locale.ROOT);
            boolean credential = upper.contains("PASSWORD") || upper.contains("SECRET") || upper.contains("TOKEN") || upper.endsWith("_KEY") || upper.contains("API_KEY");
            if (credential && value != null && value.length() >= 8 && value.length() <= 256) found.add(value);
        });
        return found;
    }

    /** Hallazgos como "categoría en el desplazamiento N"; el valor encontrado no se incluye. Visible para su prueba. */
    static List<String> scan(String output, List<String> secrets) {
        var findings = new ArrayList<String>();
        SHAPES.forEach((category, pattern) -> {
            Matcher m = pattern.matcher(output);
            while (m.find() && findings.size() < 50) findings.add(category + " en el desplazamiento " + m.start());
        });
        for (String secret : secrets) {
            int at = output.indexOf(secret);
            if (at >= 0) findings.add("valor conocido (" + secret.length() + " caracteres) en el desplazamiento " + at);
        }
        return findings;
    }
}
