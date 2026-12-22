package com.example.reservations.infrastructure.resilience;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.*;

/** Etapa 18: toda respuesta degradada deja rastro en una métrica Y en un log, y el log no lleva datos de la solicitud. */
class DegradedResponsesTest {
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private final AtomicLong nanos = new AtomicLong(1_000_000_000L);
    private final ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger("resilience.fallback");
    private final ListAppender<ILoggingEvent> events = new ListAppender<>();
    private final DegradedResponses degraded = new DegradedResponses(metrics, new ThrottledLog(logger, Duration.ofMinutes(1), nanos::get));

    @BeforeEach void attach() { events.start(); logger.addAppender(events); }
    @AfterEach void detach() { logger.detachAppender(events); }

    private long withReason(String reason) {
        return events.list.stream().filter(e -> e.getKeyValuePairs().stream().anyMatch(kv -> kv.key.equals("reason") && reason.equals(kv.value))).count();
    }

    @Test void everyDegradedResponseIsCountedButTheWarningIsThrottledPerReason() {
        degraded.catalogStale("circuit_open");
        degraded.catalogStale("circuit_open");
        degraded.catalogStale("deadline");
        assertThat(metrics.get("reservations.catalog.fallback").tag("reason", "circuit_open").counter().count()).isEqualTo(2);
        assertThat(metrics.get("reservations.catalog.fallback").tag("reason", "deadline").counter().count()).isEqualTo(1);
        assertThat(events.list).allMatch(e -> e.getFormattedMessage().contains("Respuesta degradada") && e.getFormattedMessage().contains("dato viejo"));
        assertThat(withReason("circuit_open")).as("el aviso se limita, el contador no").isEqualTo(1);
        assertThat(withReason("deadline")).isEqualTo(1);
    }

    @Test void theWarningIsWrittenAgainAfterTheInterval() {
        degraded.catalogStale("error");
        nanos.addAndGet(Duration.ofSeconds(61).toNanos());
        degraded.catalogStale("error");
        assertThat(withReason("error")).isEqualTo(2);
    }

    @Test void theWarningCarriesOnlyTheReasonNeverRequestData() {
        degraded.catalogStale("saturated");
        var event = events.list.getFirst();
        // Mensaje constante y campos fijos: no hay sitio para códigos, pasajeros ni identificadores.
        assertThat(event.getFormattedMessage()).isEqualTo("Respuesta degradada: existencia del aeropuerto servida con dato viejo");
        assertThat(event.getLevel()).isEqualTo(ch.qos.logback.classic.Level.WARN);
        assertThat(event.getKeyValuePairs()).extracting(kv -> kv.key + "=" + kv.value)
                .containsExactly("event=degraded.response", "dependency=catalog", "reason=saturated");
    }
}
