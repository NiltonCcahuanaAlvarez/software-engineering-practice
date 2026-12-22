package com.example.reservations.infrastructure.logging;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

/** Auditoría O-01, O-02 y O-11 (docs/20-auditoria-observabilidad.md): la última red de redacción. */
class RedactingJsonCustomizerTest {
    private final RedactingJsonCustomizer plain = new RedactingJsonCustomizer();

    @Test void anOpaqueCredentialIsRedactedByItsConfiguredValueEvenWithoutAnyRecognizableShape() {
        var redactor = new RedactingJsonCustomizer(List.of("SUPER-SECRET-KEY-0123456789"));
        assertThat(redactor.redact("http-outgoing-0 >> algo SUPER-SECRET-KEY-0123456789 fin")).doesNotContain("SUPER-SECRET").contains("[REDACTED]");
    }

    @Test void secretsAreLearnedFromTheEnvironmentByTheNameOfTheProperty() {
        var env = new MockEnvironment()
                .withProperty("reservations.airport-provider.auth-value", "clave-del-catalogo-123")
                .withProperty("spring.datasource.password", "contrasena-de-la-base")
                .withProperty("DB_MIGRATION_PASSWORD", "otra-contrasena-123")
                .withProperty("reservations.security.token-enabled", "verdadero-largo")        // el nombre termina en -enabled: no es un secreto
                .withProperty("spring.security.oauth2.token-uri", "https://emisor.example/token")  // una URL no es un secreto
                .withProperty("reservations.airport-provider.auth-header", "X-API-Key");         // el nombre de la cabecera tampoco
        var secrets = RedactingJsonCustomizer.secretsOf(env);
        assertThat(secrets).contains("clave-del-catalogo-123", "contrasena-de-la-base", "otra-contrasena-123")
                .doesNotContain("verdadero-largo", "https://emisor.example/token", "X-API-Key");
        assertThat(new RedactingJsonCustomizer(env).redact("usa contrasena-de-la-base y X-API-Key")).doesNotContain("contrasena-de-la-base").contains("X-API-Key");
    }

    @Test void theApiKeyHeaderThatTheHttpClientWritesAtDebugIsRedactedEvenIfItsValueIsUnknown() {
        assertThat(plain.redact("http-outgoing-0 >> X-API-Key: SUPER-SECRET-KEY-0123456789")).doesNotContain("SUPER-SECRET").contains("X-API-Key");
        assertThat(plain.redact("http-outgoing-0 >> Authorization: Bearer abcdefghijklmnop12345")).doesNotContain("abcdefghijklmnop12345");
        assertThat(plain.redact("http-outgoing-0 >> Cookie: sesion=abc123def456")).doesNotContain("abc123def456");
    }

    @Test void credentialsCarriedByAJdbcUrlAreRedactedIncludingTheOnesFlywayDoesNotMask() {
        String url = "Database: jdbc:postgresql://db:5432/reservas?sslmode=verify-full&sslpassword=CANARIO-SSL-PASSWORD&user=app&password=otra&currentSchema=public";
        String redacted = plain.redact(url);
        assertThat(redacted).doesNotContain("CANARIO-SSL-PASSWORD").doesNotContain("password=otra");
        assertThat(redacted).contains("sslmode=verify-full").contains("currentSchema=public").contains("jdbc:postgresql://db:5432/reservas");
    }

    @Test void jwtsBearerHeadersAndEmailsAreStillRedactedAndOrdinaryTextIsUntouched() {
        String jwt = "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJ1c2VyLTEifQ.firmafirmafirma";
        assertThat(plain.redact("token " + jwt + " fin")).doesNotContain(jwt);
        assertThat(plain.redact("escribió ana.perez+x@example.co.uk")).doesNotContain("ana.perez").contains("[REDACTED]");
        assertThat(plain.redact("dos a@b.io y c.d@e.org juntos")).doesNotContain("a@b.io").doesNotContain("c.d@e.org");
        assertThat(plain.redact("Reserva creada")).isEqualTo("Reserva creada");
        assertThat(plain.redact("invalid_or_missing_token")).as("el nombre de una razón no es un par nombre=valor").isEqualTo("invalid_or_missing_token");
        assertThat(plain.redact("a@b")).as("una arroba sin dominio no es un email").isEqualTo("a@b");
        assertThat(plain.redact("@@@@@ y @ solas")).isEqualTo("@@@@@ y @ solas");
        assertThat(plain.redact(null)).isNull();
    }

    /** O-11: el costo es lineal. Antes, 32 000 caracteres alfanuméricos seguidos tardaban 13 s en el hilo que escribe el log. */
    @Test void redactionCostStaysLinearOnLongInputsWithoutSeparators() {
        for (String shape : List.of("a".repeat(200_000), "a".repeat(100_000) + "@" + "b".repeat(100_000), "@".repeat(100_000), "eyJ".repeat(60_000), "password=".repeat(20_000))) {
            long started = System.nanoTime();
            String result = plain.redact(shape);
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;
            assertThat(elapsedMs).as("%d caracteres tardaron %d ms", shape.length(), elapsedMs).isLessThan(500);
            assertThat(result.length()).as("el valor queda acotado").isLessThanOrEqualTo((int) (RedactingJsonCustomizer.MAX_VALUE_CHARS * 12L + 64));
        }
    }

    @Test void aValueLongerThanTheCapIsTruncatedAndSaysSo() {
        String result = plain.redact("x ".repeat(10_000));
        assertThat(result).contains("[truncado").hasSizeLessThan(RedactingJsonCustomizer.MAX_VALUE_CHARS + 64);
    }

    /**
     * Spring Boot instancia el customizer por reflexión al leer {@code logging.structured.json.customizer} y le inyecta el entorno ya
     * cargado. Si el constructor deja de aceptar {@code Environment}, la redacción por valor se desactiva sin que nada falle: por eso se fija aquí.
     * (La redacción por valor se aprende UNA vez, al inicializar el registro de la JVM; por eso no se prueba en un contexto de Spring compartido.)
     */
    @Test void bootCanBuildTheCustomizerWithTheEnvironmentAndItLearnsTheSecretsOfThatEnvironment() throws Exception {
        var constructor = RedactingJsonCustomizer.class.getConstructor(org.springframework.core.env.Environment.class);
        var env = new MockEnvironment().withProperty("reservations.airport-provider.auth-value", "SUPER-SECRET-KEY-0123456789");
        var customizer = constructor.newInstance(env);
        assertThat(customizer.redact("valor SUPER-SECRET-KEY-0123456789 fin")).doesNotContain("SUPER-SECRET").contains("[REDACTED]");
        assertThat(RedactingJsonCustomizer.class.getConstructor().newInstance().redact("valor SUPER-SECRET-KEY-0123456789 fin")).as("sin entorno no conoce el valor").contains("SUPER-SECRET");
    }
}
