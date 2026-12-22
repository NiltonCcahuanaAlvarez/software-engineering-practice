package com.example.reservations.infrastructure.logging;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

class CorrelationTest {
    @AfterEach void clean() { MDC.clear(); }

    @Test void aNestedScopeRestoresTheOuterCorrelationAndAnEmptyThreadIsLeftClean() {
        try (var outer = Correlation.open("ciclo")) {
            try (var inner = Correlation.open("mensaje")) { assertThat(MDC.get(Correlation.KEY)).isEqualTo("mensaje"); }
            assertThat(MDC.get(Correlation.KEY)).as("el mensaje no borra el ciclo").isEqualTo("ciclo");
        }
        assertThat(MDC.get(Correlation.KEY)).as("no se filtra al siguiente trabajo del hilo").isNull();
    }

    @Test void openIfAbsentRespectsAnExistingCorrelation() {
        try (var outer = Correlation.open("externa")) {
            try (var inner = Correlation.openIfAbsent("interna")) { assertThat(MDC.get(Correlation.KEY)).isEqualTo("externa"); }
            assertThat(MDC.get(Correlation.KEY)).isEqualTo("externa");
        }
        try (var fresh = Correlation.openIfAbsent("nueva")) { assertThat(MDC.get(Correlation.KEY)).isEqualTo("nueva"); }
    }

    @Test void everyCycleGetsItsOwnCorrelationThatIsAUuid() {
        String first, second;
        try (var c = Correlation.cycle()) { first = MDC.get(Correlation.KEY); assertThat(Correlation.currentUuid()).isPresent(); }
        try (var c = Correlation.cycle()) { second = MDC.get(Correlation.KEY); }
        assertThat(first).isNotEqualTo(second);
        assertThat(UUID.fromString(first)).isNotNull();
    }

    @Test void aNonUuidCorrelationIsNotAUuidButIsStillWritten() {
        try (var c = Correlation.open("startup")) {
            assertThat(Correlation.current()).contains("startup");
            assertThat(Correlation.currentUuid()).isEmpty();
        }
    }

    @Test void theLogContextPortReplacesAndRestoresTheCorrelationAndIgnoresNull() {
        var context = new MdcLogContext();
        UUID id = UUID.randomUUID();
        try (var outer = Correlation.open("ciclo")) {
            try (var scope = context.with(id)) { assertThat(MDC.get(Correlation.KEY)).isEqualTo(id.toString()); }
            assertThat(MDC.get(Correlation.KEY)).isEqualTo("ciclo");
            try (var scope = context.with(null)) { assertThat(MDC.get(Correlation.KEY)).as("sin id se conserva el del ciclo").isEqualTo("ciclo"); }
        }
    }

    @Test void redactionHidesJwtsBearerHeadersAndEmailsButLeavesOrdinaryTextAlone() {
        String jwt = "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJ1c2VyLTEifQ.firmafirmafirma";
        assertThat(new RedactingJsonCustomizer().redact("token " + jwt + " fin")).doesNotContain(jwt).contains("[REDACTED]");
        assertThat(new RedactingJsonCustomizer().redact("Authorization: Bearer abcdefghijklmnop12345")).doesNotContain("abcdefghijklmnop12345");
        assertThat(new RedactingJsonCustomizer().redact("escribió ana.perez+x@example.co.uk")).doesNotContain("ana.perez").contains("[REDACTED]");
        assertThat(new RedactingJsonCustomizer().redact("Reserva creada")).isEqualTo("Reserva creada");
        assertThat(new RedactingJsonCustomizer().redact("LIM")).isEqualTo("LIM");
        assertThat(new RedactingJsonCustomizer().redact(null)).isNull();
    }

    @Test void stackFramesNeverIncludeTheExceptionMessage() {
        var error = new IllegalStateException("SELECT * FROM pasajero WHERE documento='123'", new RuntimeException("causa con datos"));
        var root = StackFrames.root(error);
        assertThat(root.getMessage()).isEqualTo("causa con datos");
        var frames = StackFrames.top(root, 3);
        assertThat(frames).hasSize(3).allMatch(f -> f.contains("(") && !f.contains("causa con datos"));
    }
}
