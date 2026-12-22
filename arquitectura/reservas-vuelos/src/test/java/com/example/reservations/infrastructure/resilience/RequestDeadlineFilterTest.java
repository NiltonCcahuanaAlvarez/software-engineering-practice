package com.example.reservations.infrastructure.resilience;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;

class RequestDeadlineFilterTest {
    private final RequestDeadlineFilter filter = new RequestDeadlineFilter(
            new ResilienceProperties(new ResilienceProperties.Budget(Duration.ofSeconds(4), Duration.ofMillis(4500), Duration.ofSeconds(2), Duration.ofSeconds(3)),
                    null, null, null, null, null));

    private Optional<Duration> budgetSeenBy(String method, String path) throws Exception {
        var seen = new AtomicReference<Optional<Duration>>();
        filter.doFilter(new MockHttpServletRequest(method, path), new MockHttpServletResponse(),
                (request, response) -> seen.set(RequestBudget.remaining()));
        return seen.get();
    }

    @Test void eachOperationGetsItsOwnCeiling() throws Exception {
        assertThat(budgetSeenBy("POST", "/api/v1/reservas").orElseThrow()).isBetween(Duration.ofMillis(3500), Duration.ofSeconds(4));
        assertThat(budgetSeenBy("PUT", "/api/v1/reservas/1").orElseThrow()).isBetween(Duration.ofMillis(4000), Duration.ofMillis(4500));
        assertThat(budgetSeenBy("DELETE", "/api/v1/reservas/1").orElseThrow()).isBetween(Duration.ofMillis(1500), Duration.ofSeconds(2));
        assertThat(budgetSeenBy("GET", "/api/v1/reservas").orElseThrow()).isBetween(Duration.ofMillis(2500), Duration.ofSeconds(3));
    }

    @Test void onlyTheApiIsBudgeted() throws Exception {
        assertThat(budgetSeenBy("GET", "/actuator/health")).isEmpty();
        assertThat(budgetSeenBy("GET", "/swagger-ui/index.html")).isEmpty();
    }

    @Test void theBudgetNeverOutlivesTheRequestEvenWhenTheChainFails() {
        assertThatThrownBy(() -> filter.doFilter(new MockHttpServletRequest("POST", "/api/v1/reservas"), new MockHttpServletResponse(),
                (request, response) -> { throw new IllegalStateException("boom"); })).isInstanceOf(IllegalStateException.class);
        assertThat(RequestBudget.remaining()).isEmpty();
    }
}
