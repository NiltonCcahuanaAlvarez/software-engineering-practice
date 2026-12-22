package com.example.reservations.infrastructure.adapter.out.airport;
import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.Set;
import static org.assertj.core.api.Assertions.*;

/** docs/19-observabilidad.md §4.3: una llamada real al origen, un resultado de un conjunto cerrado, y nunca el código de ciudad. */
class CatalogCallsMetricTest {
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    private BudgetedCityLookupClient client(CityLookupClient delegate) { return new BudgetedCityLookupClient(delegate, Duration.ofSeconds(2), meters); }
    private long calls(String outcome) {
        var timer = meters.find("reservations.catalog.calls").tag("outcome", outcome).timer();
        return timer == null ? 0 : timer.count();
    }

    @Test void successNotFoundAndEveryFailureKindAreCountedUnderTheirOwnOutcome() {
        assertThat(client(code -> true).exists("LIM")).isTrue();
        assertThat(client(code -> false).exists("XXX")).isFalse();
        for (var kind : ExternalCatalogException.Kind.values()) {
            if (kind == ExternalCatalogException.Kind.DEADLINE) continue;
            assertThatThrownBy(() -> client(code -> { throw new ExternalCatalogException(kind, 500); }).exists("LIM")).isInstanceOf(ExternalCatalogException.class);
        }
        assertThat(calls("ok")).isEqualTo(1);
        assertThat(calls("not_found")).isEqualTo(1);
        assertThat(calls("client_error")).isEqualTo(1);
        assertThat(calls("upstream_error")).isEqualTo(1);
        assertThat(calls("transport")).isEqualTo(1);
        assertThat(calls("invalid_response")).isEqualTo(1);
        Set<String> closed = Set.of("ok", "not_found", "client_error", "upstream_error", "transport", "invalid_response", "deadline", "saturated", "circuit_open");
        meters.find("reservations.catalog.calls").timers().forEach(t -> assertThat(closed).contains(t.getId().getTag("outcome")));
        meters.find("reservations.catalog.calls").timers().forEach(t -> assertThat(t.getId().getTags()).hasSize(1));
    }

    @Test void theRequestAccumulatesItsCatalogCallsAndTimeForTheAccessLine() throws Exception {
        try (var scope = RequestBudget.open(Duration.ofSeconds(4), null)) {
            client(code -> true).exists("LIM");
            client(code -> true).exists("CUZ");
            var snapshot = RequestBudget.snapshot().orElseThrow();
            assertThat(snapshot.catalogCalls()).isEqualTo(2);
            assertThat(snapshot.catalogNanos()).isPositive();
        }
    }

    @Test void aFailedCallLeavesAWarningThatNeverNamesTheCity() {
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger("dependency.catalog");
        var events = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        events.start(); logger.addAppender(events);
        try {
            assertThatThrownBy(() -> client(code -> { throw new ExternalCatalogException(ExternalCatalogException.Kind.SERVER_ERROR, 500); }).exists("SECRETA"))
                    .isInstanceOf(ExternalCatalogException.class);
        } finally { logger.detachAppender(events); }
        assertThat(events.list).hasSize(1);
        var event = events.list.getFirst();
        assertThat(event.getLevel()).isEqualTo(ch.qos.logback.classic.Level.WARN);
        assertThat(event.getKeyValuePairs()).extracting(kv -> kv.key + "=" + kv.value)
                .contains("event=dependency.call", "dependency=catalog", "outcome=upstream_error");
        assertThat(event.getFormattedMessage() + event.getKeyValuePairs()).doesNotContain("SECRETA");
    }
}
