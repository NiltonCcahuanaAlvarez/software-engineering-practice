package com.example.reservations.infrastructure.resilience;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import static org.assertj.core.api.Assertions.*;

class RequestBudgetTest {
    private final AtomicLong nanos = new AtomicLong();
    private void advance(Duration d) { nanos.addAndGet(d.toNanos()); }

    @AfterEach void clear() {
        // Un presupuesto filtrado entre peticiones del contenedor sería un error grave: se comprueba en cada prueba.
        RequestBudget.open(Duration.ofSeconds(1), null).close();
    }

    @Test void withoutARequestEverythingBehavesAsBefore() {
        assertThat(RequestBudget.remaining()).isEmpty();
        assertThatCode(RequestBudget::checkpoint).doesNotThrowAnyException();
        assertThat(RequestBudget.catalogAttemptTimeout(Duration.ofSeconds(2))).contains(Duration.ofSeconds(2));
        assertThatCode(() -> RequestBudget.markDegraded("airport-catalog")).doesNotThrowAnyException();
        assertThat(RequestBudget.currentAttemptTimeout()).isNull();
    }

    @Test void remainingCountsDownAndIsNeverNegative() {
        try (var scope = RequestBudget.open(Duration.ofSeconds(4), null, nanos::get)) {
            assertThat(RequestBudget.remaining()).contains(Duration.ofSeconds(4));
            advance(Duration.ofSeconds(1));
            assertThat(RequestBudget.remaining()).contains(Duration.ofSeconds(3));
            advance(Duration.ofSeconds(10));
            assertThat(RequestBudget.remaining()).contains(Duration.ZERO);
        }
    }

    @Test void noNewCallStartsWithLessThanTheMinimumStep() {
        try (var scope = RequestBudget.open(Duration.ofSeconds(1), null, nanos::get)) {
            advance(Duration.ofMillis(699));
            assertThatCode(RequestBudget::checkpoint).doesNotThrowAnyException();
            advance(Duration.ofMillis(2)); // quedan 299 ms
            assertThatThrownBy(RequestBudget::checkpoint).isInstanceOf(DeadlineExceededException.class);
        }
    }

    @Test void catalogAttemptIsCappedAndNeverEatsTheWriteReserve() {
        try (var scope = RequestBudget.open(Duration.ofSeconds(4), null, nanos::get)) {
            // 4,0 − 1,25 de reserva = 2,75 disponible: manda el timeout configurado.
            assertThat(RequestBudget.catalogAttemptTimeout(Duration.ofSeconds(2))).contains(Duration.ofSeconds(2));
            advance(Duration.ofMillis(1500)); // quedan 2,5 ⇒ 1,25 utilizable
            assertThat(RequestBudget.catalogAttemptTimeout(Duration.ofSeconds(2))).contains(Duration.ofMillis(1250));
            advance(Duration.ofMillis(1100)); // quedan 1,4 ⇒ 0,15 < 0,3: ya no cabe un intento útil
            assertThat(RequestBudget.catalogAttemptTimeout(Duration.ofSeconds(2))).isEmpty();
        }
    }

    @Test void closingTheScopeLeavesNothingBehindForTheNextRequestOnTheSameThread() {
        var scope = RequestBudget.open(Duration.ofSeconds(4), null, nanos::get);
        var attempt = RequestBudget.attemptTimeout(Duration.ofMillis(500));
        assertThat(RequestBudget.currentAttemptTimeout()).isEqualTo(Duration.ofMillis(500));
        attempt.close();
        assertThat(RequestBudget.currentAttemptTimeout()).isNull();
        RequestBudget.attemptTimeout(Duration.ofMillis(500));
        scope.close();
        assertThat(RequestBudget.remaining()).isEmpty();
        assertThat(RequestBudget.currentAttemptTimeout()).isNull();
    }

    @Test void degradedResponsesAreDeclaredInAHeaderButACommittedOneIsLeftAlone() {
        var response = new MockHttpServletResponse();
        try (var scope = RequestBudget.open(Duration.ofSeconds(4), response, nanos::get)) {
            RequestBudget.markDegraded("airport-catalog");
            RequestBudget.markDegraded("airport-catalog");
            RequestBudget.markDegraded("other");
            assertThat(response.getHeader(RequestBudget.DEGRADED_HEADER)).isEqualTo("airport-catalog,other");
        }
        var committed = new MockHttpServletResponse();
        committed.setCommitted(true);
        try (var scope = RequestBudget.open(Duration.ofSeconds(4), committed, nanos::get)) {
            RequestBudget.markDegraded("airport-catalog");
        }
        assertThat(committed.getHeader(RequestBudget.DEGRADED_HEADER)).isNull();
    }

    @Test void invalidBudgetsAreRejected() {
        assertThatIllegalArgumentException().isThrownBy(() -> RequestBudget.open(Duration.ZERO, null));
        assertThatIllegalArgumentException().isThrownBy(() -> RequestBudget.open(Duration.ofSeconds(-1), null));
    }

    @Test void cacheTimeIsCappedPerRequestAndEachRequestStartsWithAFreshAllowance() {
        try (var scope = RequestBudget.open(Duration.ofSeconds(4), null, nanos::get)) {
            assertThat(RequestBudget.cacheAvailable()).isTrue();
            RequestBudget.chargeCache(Duration.ofMillis(299).toNanos());
            assertThat(RequestBudget.cacheAvailable()).isTrue();
            RequestBudget.chargeCache(Duration.ofMillis(2).toNanos()); // 301 ms ≥ tope de 300 ms
            assertThat(RequestBudget.cacheAvailable()).isFalse();
            RequestBudget.chargeCache(-5); // un valor negativo jamás devuelve crédito
            assertThat(RequestBudget.cacheAvailable()).isFalse();
        }
        try (var scope = RequestBudget.open(Duration.ofSeconds(4), null, nanos::get)) {
            assertThat(RequestBudget.cacheAvailable()).as("petición nueva, tope nuevo").isTrue();
        }
        assertThat(RequestBudget.cacheAvailable()).as("fuera de una petición HTTP no hay tope").isTrue();
        assertThatCode(() -> RequestBudget.chargeCache(Long.MAX_VALUE)).doesNotThrowAnyException();
        assertThat(RequestBudget.cacheAvailable()).isTrue();
    }
}
