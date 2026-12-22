package com.example.reservations.infrastructure.resilience;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.*;

class ThrottledLogTest {
    private final AtomicLong nanos = new AtomicLong(1_000_000_000L);
    private final ch.qos.logback.classic.Logger log = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger("test.throttled");
    private final ListAppender<ILoggingEvent> events = new ListAppender<>();
    private final ThrottledLog throttled = new ThrottledLog(log, Duration.ofMinutes(1), nanos::get);

    @BeforeEach void attach() { events.start(); log.addAppender(events); log.setLevel(ch.qos.logback.classic.Level.DEBUG); }
    @AfterEach void detach() { log.detachAppender(events); }

    @Test void theFirstOccurrenceIsAlwaysWrittenAndRepetitionsAreSuppressedWithinTheInterval() {
        assertThat(throttled.log(Level.WARN, "consumer", "task.failed", "Falló", "task", "inbox-consume")).isTrue();
        nanos.addAndGet(Duration.ofSeconds(59).toNanos());
        assertThat(throttled.log(Level.WARN, "consumer", "task.failed", "Falló", "task", "inbox-consume")).isFalse();
        assertThat(events.list).hasSize(1);
    }

    @Test void theRecordIsStructuredWithAConstantMessageAndKeyValuePairs() {
        throttled.log(Level.WARN, "consumer", "task.failed", "Falló", "task", "inbox-consume", "errorClass", "IllegalStateException");
        var event = events.list.getFirst();
        assertThat(event.getFormattedMessage()).isEqualTo("Falló");
        assertThat(event.getLevel()).isEqualTo(ch.qos.logback.classic.Level.WARN);
        assertThat(event.getKeyValuePairs()).extracting(kv -> kv.key + "=" + kv.value)
                .containsExactly("event=task.failed", "task=inbox-consume", "errorClass=IllegalStateException");
    }

    @Test void itWritesAgainOnceTheIntervalHasPassed() {
        throttled.log(Level.WARN, "consumer", "task.failed", "Falló");
        nanos.addAndGet(Duration.ofSeconds(61).toNanos());
        assertThat(throttled.log(Level.WARN, "consumer", "task.failed", "Falló")).isTrue();
        assertThat(events.list).hasSize(2);
    }

    @Test void theNextRecordThatIsWrittenSaysHowManyWereSuppressed() {
        throttled.log(Level.WARN, "db", "dependency.call", "Base caída");
        for (int i = 0; i < 7; i++) throttled.log(Level.WARN, "db", "dependency.call", "Base caída");
        nanos.addAndGet(Duration.ofSeconds(61).toNanos());
        throttled.log(Level.WARN, "db", "dependency.call", "Base caída");
        assertThat(events.list).hasSize(2);
        assertThat(events.list.get(0).getKeyValuePairs()).extracting(kv -> kv.key).doesNotContain("suppressed");
        assertThat(events.list.get(1).getKeyValuePairs()).extracting(kv -> kv.key + "=" + kv.value).contains("suppressed=7");
        nanos.addAndGet(Duration.ofSeconds(61).toNanos());
        throttled.log(Level.WARN, "db", "dependency.call", "Base caída");
        assertThat(events.list.get(2).getKeyValuePairs()).extracting(kv -> kv.key).as("el contador se reinicia").doesNotContain("suppressed");
    }

    @Test void differentKeysAreThrottledIndependently() {
        assertThat(throttled.log(Level.WARN, "dispatch:IllegalStateException", "task.failed", "m")).isTrue();
        assertThat(throttled.log(Level.WARN, "worker:IllegalStateException", "task.failed", "m")).isTrue();
        assertThat(throttled.log(Level.WARN, "dispatch:IllegalStateException", "task.failed", "m")).isFalse();
    }

    @Test void theKeyTableIsBoundedSoAnUnboundedSourceOfKeysCannotExhaustMemory() {
        for (int i = 0; i < ThrottledLog.MAX_KEYS + 5; i++) throttled.log(Level.INFO, "actor-" + i, "security.rejected", "m");
        // Al llegar al tope se vacía: la primera clave vuelve a escribirse en lugar de recordarse para siempre.
        assertThat(throttled.log(Level.INFO, "actor-0", "security.rejected", "m")).isTrue();
    }
}
