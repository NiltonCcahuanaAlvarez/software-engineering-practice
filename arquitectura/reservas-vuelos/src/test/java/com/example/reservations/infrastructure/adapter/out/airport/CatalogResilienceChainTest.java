package com.example.reservations.infrastructure.adapter.out.airport;
import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.infrastructure.resilience.BreakerSettings;
import com.example.reservations.infrastructure.resilience.FailurePolicies;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import com.example.reservations.infrastructure.resilience.ResilienceProperties;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicInteger;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

/** Cadena real: reintentos → circuito → recorte por plazo → origen simulado. Cubre los tres modos de falla. */
class CatalogResilienceChainTest {
    private final AtomicInteger calls = new AtomicInteger();
    private final Queue<Object> script = new ArrayDeque<>();
    private Object fallbackBehavior = Boolean.TRUE;

    private final CityLookupClient origin = code -> {
        calls.incrementAndGet();
        Object next = script.isEmpty() ? fallbackBehavior : script.poll();
        if (next instanceof RuntimeException failure) throw failure;
        return (Boolean) next;
    };

    private static ExternalCatalogException failure(ExternalCatalogException.Kind kind, Integer status) { return new ExternalCatalogException(kind, status); }
    private static CircuitBreaker breaker(BreakerSettings settings) { return FailurePolicies.breaker("test", settings, FailurePolicies::catalogFailure); }
    private static Retry fastRetry() {
        return FailurePolicies.retry("test", new ResilienceProperties.CatalogRetry(3, Duration.ofMillis(1), 1.0, Duration.ofMillis(2), 0.0));
    }
    private CityLookupClient chain(CircuitBreaker breaker) {
        return new RetryingCityLookupClient(new CircuitBreakingCityLookupClient(new BudgetedCityLookupClient(origin, Duration.ofSeconds(2)), breaker), fastRetry());
    }
    private static final BreakerSettings QUICK = new BreakerSettings(false, 10, 4, 50f, Duration.ofSeconds(1), 100f, Duration.ofMillis(150), 2);

    @Test void randomErrorsAreAbsorbedByRetriesAndNeverReachTheUser() {
        script.add(failure(TRANSPORT, null)); script.add(failure(SERVER_ERROR, 503)); script.add(true);
        var breaker = breaker(QUICK);
        assertThat(chain(breaker).exists("LIM")).isTrue();
        assertThat(calls.get()).isEqualTo(3);
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED); // 2 fallos de 3 intentos, pero faltan llamadas mínimas
    }

    @Test void persistentTransientFailureStopsAfterThreeAttempts() {
        fallbackBehavior = failure(SERVER_ERROR, 503);
        assertThatThrownBy(() -> chain(breaker(QUICK)).exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                e -> assertThat(e.kind()).isEqualTo(SERVER_ERROR));
        assertThat(calls.get()).isEqualTo(3);
    }

    @Test void nonTransientErrorsAreNotRetried() {
        for (var error : new ExternalCatalogException[]{failure(SERVER_ERROR, 500), failure(CLIENT_ERROR, 429),
                failure(CLIENT_ERROR, 404), failure(INVALID_RESPONSE, 200)}) {
            calls.set(0); script.clear(); script.add(error);
            assertThatThrownBy(() -> chain(breaker(QUICK)).exists("LIM")).isSameAs(error);
            assertThat(calls.get()).as(error.kind() + " " + error.upstreamStatus()).isEqualTo(1);
        }
    }

    @Test void aMissingCityOrBadCredentialNeverOpensTheCircuit() {
        fallbackBehavior = failure(CLIENT_ERROR, 404);
        var breaker = breaker(QUICK);
        var client = chain(breaker);
        for (int i = 0; i < 12; i++) assertThatThrownBy(() -> client.exists("XXX")).isInstanceOf(ExternalCatalogException.class);
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(breaker.getMetrics().getNumberOfFailedCalls()).isZero();
    }

    @Test void totalOutageOpensTheCircuitCountingEveryRealAttemptThenFailsFastWithoutCalling() {
        fallbackBehavior = failure(TRANSPORT, null);
        var breaker = breaker(QUICK);
        var client = chain(breaker);
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class, e -> assertThat(e.kind()).isEqualTo(TRANSPORT));
        // El 4.º intento real abre el circuito; el 5.º recibe CIRCUIT_OPEN y el reintento no sigue durmiendo.
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class, e -> assertThat(e.kind()).isEqualTo(CIRCUIT_OPEN));
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(calls.get()).isEqualTo(4);
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class, e -> assertThat(e.kind()).isEqualTo(CIRCUIT_OPEN));
        assertThat(calls.get()).as("con el circuito abierto no se llama al catálogo").isEqualTo(4);
    }

    @Test void anOpenCircuitRecoversByItselfAndClosesAfterSuccessfulProbes() {
        fallbackBehavior = failure(TRANSPORT, null);
        var breaker = breaker(QUICK);
        var client = chain(breaker);
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.HALF_OPEN));
        fallbackBehavior = Boolean.TRUE; // el catálogo volvió
        assertThat(client.exists("LIM")).isTrue();
        assertThat(client.exists("LIM")).isTrue();
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test void aFailedProbeReopensTheCircuit() {
        fallbackBehavior = failure(TRANSPORT, null);
        var breaker = breaker(QUICK);
        var client = chain(breaker);
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
        await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.HALF_OPEN));
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
        // Las dos sondas fallaron: no cierra (si ya pasó otra espera podría estar de nuevo en semiabierto).
        assertThat(breaker.getState()).isNotEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(breaker.getMetrics().getNumberOfFailedCalls()).isGreaterThanOrEqualTo(2);
    }

    @Test void aSlowButAnsweringCatalogAlsoOpensTheCircuit() {
        var breaker = breaker(new BreakerSettings(false, 10, 3, 50f, Duration.ofMillis(20), 100f, Duration.ofSeconds(5), 1));
        CityLookupClient slow = code -> { try { Thread.sleep(40); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } return true; };
        var client = new CircuitBreakingCityLookupClient(slow, breaker);
        for (int i = 0; i < 3; i++) assertThat(client.exists("LIM")).isTrue();
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class, e -> assertThat(e.kind()).isEqualTo(CIRCUIT_OPEN));
    }

    @Test void anAttemptCutShortByTheRequestBudgetIsAmbiguousSoItIsNotRetriedNorCounted() {
        fallbackBehavior = failure(TRANSPORT, null); // el intento recortado vence antes de lo normal
        var breaker = breaker(QUICK);
        try (var scope = RequestBudget.open(Duration.ofMillis(1700), null)) {
            assertThatThrownBy(() -> chain(breaker).exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                    e -> assertThat(e.kind()).isEqualTo(DEADLINE));
        }
        assertThat(calls.get()).isEqualTo(1);
        assertThat(breaker.getMetrics().getNumberOfFailedCalls()).isZero();
    }

    @Test void withNoRoomLeftBeyondTheWriteReserveTheCatalogIsNotCalledAtAll() {
        try (var scope = RequestBudget.open(Duration.ofMillis(1500), null)) {
            assertThatThrownBy(() -> chain(breaker(QUICK)).exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                    e -> assertThat(e.kind()).isEqualTo(DEADLINE));
        }
        assertThat(calls.get()).isZero();
    }

    /** H1: un catálogo que no contesta aporta un solo fallo por petición; con los valores por defecto deben bastar 5 peticiones. */
    @Test void aHungCatalogOpensTheProductionCircuitAfterFiveRequestsAndReportsTheRealCauseNotDeadline() {
        var production = new ResilienceProperties.CatalogBreaker(10, 5, 50f, Duration.ofMillis(500), 80f, Duration.ofSeconds(30), 3).settings();
        var breaker = breaker(production);
        // El origen "no contesta": consume el timeout del intento (el que fijó el recorte por plazo) y vence.
        CityLookupClient hung = code -> {
            calls.incrementAndGet();
            try { Thread.sleep(RequestBudget.currentAttemptTimeout().toMillis()); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            throw failure(TRANSPORT, null);
        };
        CityLookupClient client = new RetryingCityLookupClient(new CircuitBreakingCityLookupClient(
                new BudgetedCityLookupClient(hung, Duration.ofMillis(300)), breaker), fastRetry());
        for (int request = 1; request <= 5; request++) {
            // 1,75 s de plazo − 1,25 s de reserva = 0,5 s: cabe un intento de 0,3 s y el reintento ya no.
            try (var scope = RequestBudget.open(Duration.ofMillis(1750), null)) {
                final int number = request;
                assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class, e -> {
                    // En la 5.ª el 5.º fallo abre el circuito y el reintento siguiente recibe CIRCUIT_OPEN: también correcto.
                    if (number < 5) assertThat(e.kind()).as("la causa real, no el plazo").isEqualTo(TRANSPORT);
                    else assertThat(e.kind()).isIn(TRANSPORT, CIRCUIT_OPEN);
                    assertThat(e.kind()).isNotEqualTo(DEADLINE);
                });
            }
        }
        assertThat(calls.get()).as("un solo intento real por petición").isEqualTo(5);
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class, e -> assertThat(e.kind()).isEqualTo(CIRCUIT_OPEN));
        assertThat(calls.get()).as("con el circuito abierto el origen no se toca").isEqualTo(5);
    }

    @Test void whenNoRealAttemptFailedBeforeTheDeadlineTheDeadlineItselfIsReported() {
        try (var scope = RequestBudget.open(Duration.ofMillis(1500), null)) {
            assertThatThrownBy(() -> chain(breaker(QUICK)).exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                    e -> assertThat(e.kind()).isEqualTo(DEADLINE));
        }
    }

    /** Etapa 18, tarea 9: el circuito se abre al alcanzar el umbral y no antes. */
    @Test void theProductionCircuitStaysClosedBelowTheMinimumAndOpensExactlyAtIt() {
        var production = new ResilienceProperties.CatalogBreaker(10, 5, 50f, Duration.ofMillis(500), 80f, Duration.ofSeconds(30), 3).settings();
        var breaker = breaker(production);
        // Un solo intento por llamada, para que cada llamada sea exactamente un fallo del circuito.
        var oneAttempt = FailurePolicies.retry("one", new ResilienceProperties.CatalogRetry(1, Duration.ofMillis(1), 1.0, Duration.ofMillis(2), 0.0));
        CityLookupClient client = new RetryingCityLookupClient(new CircuitBreakingCityLookupClient(
                new BudgetedCityLookupClient(origin, Duration.ofSeconds(2)), breaker), oneAttempt);
        fallbackBehavior = failure(SERVER_ERROR, 503);
        for (int failures = 1; failures <= 4; failures++) {
            assertThatThrownBy(() -> client.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
            assertThat(breaker.getState()).as(failures + " fallos de 5 mínimos").isEqualTo(CircuitBreaker.State.CLOSED);
        }
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
        assertThat(breaker.getState()).as("el 5.º fallo alcanza el mínimo con 100 % de fallos").isEqualTo(CircuitBreaker.State.OPEN);
    }
}
