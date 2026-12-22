package com.example.reservations;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

/** El escáner de secretos de la salida de la suite (etapa 21): detecta formas y valores conocidos, y no marca un registro normal. */
class NoSecretsInTestOutputListenerTest {
    private static final String ECS_LINE = "{\"@timestamp\":\"2026-11-07T20:00:00Z\",\"log\":{\"level\":\"INFO\",\"logger\":\"http.access\"},\"message\":\"Petición atendida\","
            + "\"actorRef\":\"639fd7e71892\",\"correlationId\":\"e2448e77-71af-4925-b0ef-e88fd104672b\",\"event\":\"http.request\",\"route\":\"/api/v1/reservas\"}";

    @Test void anOrdinaryStructuredRecordHasNoFindings() {
        assertThat(NoSecretsInTestOutputListener.scan(ECS_LINE + "\nTests run: 5, Failures: 0\n", List.of("clave-de-prueba-12345"))).isEmpty();
    }
    @Test void aJwtABearerHeaderAnEmailAndAKnownValueAreEachFoundWithoutRepeatingTheValue() {
        String jwt = "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJ1c2VyLTEifQ.firmafirmafirma";
        String output = "token " + jwt + "\nAuthorization: Bearer abcdefghijklmnopqrstuvwxyz0123\ncorreo ana.perez@example.com\nclave clave-de-prueba-12345 fin";
        var findings = NoSecretsInTestOutputListener.scan(output, List.of("clave-de-prueba-12345"));
        assertThat(findings).hasSize(4);
        assertThat(String.join(" ", findings)).contains("JWT", "Bearer", "email", "valor conocido")
                .doesNotContain(jwt).doesNotContain("ana.perez").doesNotContain("clave-de-prueba-12345").doesNotContain("abcdefghijklmnopqrstuvwxyz0123");
    }
    @Test void theSeededCanariesAreAlwaysWatchedFor() {
        for (String canary : NoSecretsInTestOutputListener.CANARIES)
            assertThat(NoSecretsInTestOutputListener.scan("antes " + canary + " después", NoSecretsInTestOutputListener.knownSecrets())).as(canary).isNotEmpty();
    }
}
