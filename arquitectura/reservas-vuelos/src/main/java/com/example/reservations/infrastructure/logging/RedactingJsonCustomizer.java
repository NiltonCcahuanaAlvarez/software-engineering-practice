package com.example.reservations.infrastructure.logging;

import org.springframework.boot.json.JsonWriter;
import org.springframework.boot.logging.structured.StructuredLoggingJsonMembersCustomizer;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.Environment;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Última red del registro estructurado (docs/19-observabilidad.md §3.3; auditoría O-01, O-02, O-11): sustituye por
 * {@code [REDACTED]} lo que NUNCA debe quedar escrito aunque alguien suba un nivel en caliente o una librería lo vuelque.
 * No es la defensa principal —que es no pasar esos datos al log—, sino lo que impide que un descuido llegue a Loki.
 *
 * <ol>
 *   <li><b>Valores conocidos:</b> todo secreto configurado en el entorno (propiedades y variables cuyo nombre contiene
 *       password, secret, token, api-key, auth-value, credential…), p. ej. la API key del catálogo o la clave de la base. Es lo
 *       único que cubre una credencial <i>opaca</i> que no tiene forma reconocible.</li>
 *   <li><b>Formas reconocibles:</b> JWT, cabecera {@code Bearer}, pares {@code nombre=valor} / {@code Nombre: valor} de
 *       contraseñas, tokens, claves y cabeceras de autenticación (incluido {@code sslpassword=} de una URL JDBC) y emails.</li>
 *   <li><b>Cota de tamaño:</b> un valor de más de {@value #MAX_VALUE_CHARS} caracteres se trunca ANTES de procesarlo, de modo que
 *       el costo por registro está acotado (el patrón de email anterior era cuadrático: 32 000 caracteres tardaban 13 s).</li>
 * </ol>
 *
 * Se registra con {@code logging.structured.json.customizer}. Todo el procesamiento es lineal en el tamaño del valor.
 */
public final class RedactingJsonCustomizer implements StructuredLoggingJsonMembersCustomizer<Object> {
    static final String REDACTED = "[REDACTED]";
    static final int MAX_VALUE_CHARS = 8192;
    static final int MIN_SECRET_LENGTH = 6;
    private static final int MAX_SECRETS = 64;
    private static final Pattern SECRET_NAME = Pattern.compile("(?i).*(password|passwd|passphrase|secret|token|api-?key|auth-?value|credential|private-?key).*");
    private static final Pattern NOT_A_SECRET_NAME = Pattern.compile("(?i).*(enabled|timeout|ttl|header|name|path|uri|url|expir\\w*|length|min|max|type|algorithm)$");
    private static final Pattern JWT = Pattern.compile("eyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]*");
    private static final Pattern BEARER = Pattern.compile("(?i)bearer\\s+[A-Za-z0-9._~+/=-]{10,}");
    /** nombre=valor o Nombre: valor de algo que es una credencial; el valor se corta en el primer separador de URL o de texto. */
    private static final Pattern NAMED_SECRET = Pattern.compile(
            "((?i:password|passwd|passphrase|secret|token|api[-_]?key|x-api-key|authorization|proxy-authorization|cookie|set-cookie))(\\s*[=:]\\s*)([^\\s&\"',;]{1,512})");

    private final List<String> knownSecrets;

    /** Constructor que Spring Boot usa al leer {@code logging.structured.json.customizer}: recibe el entorno ya cargado. */
    public RedactingJsonCustomizer(Environment environment) { this(secretsOf(environment)); }

    /** Sin entorno: sólo las formas reconocibles. */
    public RedactingJsonCustomizer() { this(List.of()); }

    RedactingJsonCustomizer(List<String> knownSecrets) {
        this.knownSecrets = knownSecrets.stream().filter(s -> s != null && s.length() >= MIN_SECRET_LENGTH)
                .distinct().sorted(Comparator.comparingInt(String::length).reversed()).limit(MAX_SECRETS).toList();
    }

    @Override public void customize(JsonWriter.Members<Object> members) {
        members.applyingValueProcessor(JsonWriter.ValueProcessor.of(String.class, this::redact));
    }

    /** Valores de las propiedades del entorno cuyo NOMBRE indica una credencial. */
    static List<String> secretsOf(Environment environment) {
        Set<String> found = new LinkedHashSet<>();
        if (environment instanceof ConfigurableEnvironment configurable) {
            for (var source : configurable.getPropertySources()) {
                if (!(source instanceof EnumerablePropertySource<?> enumerable)) continue;
                for (String name : enumerable.getPropertyNames()) {
                    if (!SECRET_NAME.matcher(name).matches() || NOT_A_SECRET_NAME.matcher(name).matches()) continue;
                    try {
                        String value = environment.getProperty(name);
                        if (value != null && value.length() >= MIN_SECRET_LENGTH && value.length() <= 512) found.add(value);
                    } catch (RuntimeException unresolvable) { /* un marcador sin resolver no es un secreto */ }
                }
            }
        }
        return new ArrayList<>(found);
    }

    String redact(String text) {
        if (text == null || text.length() < MIN_SECRET_LENGTH) return text;
        String value = text.length() > MAX_VALUE_CHARS
                ? text.substring(0, MAX_VALUE_CHARS) + "…[truncado " + (text.length() - MAX_VALUE_CHARS) + " caracteres]" : text;
        for (String secret : knownSecrets) value = value.replace(secret, REDACTED);
        value = redactJwts(value);
        value = BEARER.matcher(value).replaceAll("Bearer " + REDACTED);
        value = redactNamedSecrets(value);
        return redactEmails(value);
    }

    /**
     * JWT: tres segmentos base64url separados por punto, el primero con la cabecera {@code eyJ…}. A mano y no con una expresión regular: ante
     * {@code eyJeyJeyJ…} la expresión reintenta desde cada {@code eyJ} y recorre la corrida entera cada vez (cuadrático). Aquí, si un candidato
     * falla, se salta toda su corrida: lineal.
     */
    private static String redactJwts(String text) {
        int start = text.indexOf("eyJ");
        if (start < 0) return text;
        StringBuilder out = new StringBuilder(text.length());
        int cursor = 0, n = text.length();
        while (start >= 0) {
            int firstEnd = start + 3;
            while (firstEnd < n && isBase64Url(text.charAt(firstEnd))) firstEnd++;
            int end = -1;
            if (firstEnd - start >= 8 && firstEnd < n && text.charAt(firstEnd) == '.') {         // "eyJ" + 5 como mínimo
                int secondEnd = firstEnd + 1;
                while (secondEnd < n && isBase64Url(text.charAt(secondEnd))) secondEnd++;
                if (secondEnd - firstEnd - 1 >= 5 && secondEnd < n && text.charAt(secondEnd) == '.') {
                    end = secondEnd + 1;
                    while (end < n && isBase64Url(text.charAt(end))) end++;
                }
            }
            if (end > 0) {
                out.append(text, cursor, start).append(REDACTED);
                cursor = end;
                start = text.indexOf("eyJ", end);
            } else {
                start = text.indexOf("eyJ", firstEnd);        // la corrida entera ya se recorrió: no se reintenta desde dentro
            }
        }
        return out.append(text, cursor, n).toString();
    }
    private static boolean isBase64Url(char c) { return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-'; }

    private static String redactNamedSecrets(String text) {
        Matcher matcher = NAMED_SECRET.matcher(text);
        if (!matcher.find()) return text;
        StringBuilder out = new StringBuilder(text.length());
        int cursor = 0;
        do {
            out.append(text, cursor, matcher.start()).append(matcher.group(1)).append(matcher.group(2)).append(REDACTED);
            cursor = matcher.end();
        } while (matcher.find());
        return out.append(text, cursor, text.length()).toString();
    }

    /**
     * Emails por búsqueda de la arroba y expansión acotada (64 a la izquierda, 255 a la derecha). Un patrón
     * {@code [..]+@} reintenta desde cada posición de una corrida larga y es cuadrático; esto es lineal.
     */
    private static String redactEmails(String text) {
        int at = text.indexOf('@');
        if (at < 0) return text;
        StringBuilder out = new StringBuilder(text.length());
        int cursor = 0;
        while (at >= 0) {
            int localStart = at;
            while (localStart > cursor && at - localStart < 64 && isLocal(text.charAt(localStart - 1))) localStart--;
            int domainEnd = at + 1;
            while (domainEnd < text.length() && domainEnd - at < 256 && isDomain(text.charAt(domainEnd))) domainEnd++;
            while (domainEnd > at + 1 && (text.charAt(domainEnd - 1) == '.' || text.charAt(domainEnd - 1) == '-')) domainEnd--;
            String domain = text.substring(at + 1, domainEnd);
            int lastDot = domain.lastIndexOf('.');
            boolean email = localStart < at && lastDot > 0 && domain.length() - lastDot - 1 >= 2;
            if (email) {
                out.append(text, cursor, localStart).append(REDACTED);
                cursor = domainEnd;
                at = text.indexOf('@', domainEnd);
            } else {
                at = text.indexOf('@', at + 1);
            }
        }
        return out.append(text, cursor, text.length()).toString();
    }
    private static boolean isLocal(char c) { return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '%' || c == '+' || c == '-'; }
    private static boolean isDomain(char c) { return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '.' || c == '-'; }
}
