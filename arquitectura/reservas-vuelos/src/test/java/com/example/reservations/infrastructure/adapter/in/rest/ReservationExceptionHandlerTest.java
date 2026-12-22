package com.example.reservations.infrastructure.adapter.in.rest;
import com.example.reservations.application.exception.ExternalCatalogException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.*;
import static org.assertj.core.api.Assertions.*;

/** Auditoría H2/H6: cada 503 deja huella contable por causa, y los permanentes no invitan a reintentar. */
class ReservationExceptionHandlerTest {
    private final MeterRegistry metrics = new SimpleMeterRegistry();
    private final ReservationExceptionHandler handler = new ReservationExceptionHandler(provider(metrics));
    private final ServletWebRequest request = new ServletWebRequest(new MockHttpServletRequest("GET", "/api/v1/reservas/1"));

    private static org.springframework.beans.factory.ObjectProvider<MeterRegistry> provider(MeterRegistry registry) {
        var factory = new StaticListableBeanFactory();
        factory.addBean("registry", registry);
        return factory.getBeanProvider(MeterRegistry.class);
    }

    @Test void databaseUnavailabilityIsCountedByTypeAndAnswers503WithRetryAfter() {
        var response = handler.databaseUnavailable(new QueryTimeoutException("SELECT secret FROM t"), request);
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("5");
        assertThat(String.valueOf(response.getBody())).doesNotContain("SELECT", "secret");
        assertThat(metrics.get("reservations.persistence.unavailable").tag("category", "timeout").counter().count()).isEqualTo(1);
    }

    @Test void transientCatalogFailuresAreCountedAndInviteRetry() {
        for (var kind : new ExternalCatalogException.Kind[]{TRANSPORT, SERVER_ERROR, SATURATED, DEADLINE})
            assertThat(handler.externalCatalog(new ExternalCatalogException(kind, null), request).getHeaders().getFirst("Retry-After")).isEqualTo("5");
        assertThat(handler.externalCatalog(new ExternalCatalogException(CIRCUIT_OPEN, null), request).getHeaders().getFirst("Retry-After")).isEqualTo("30");
        assertThat(metrics.get("reservations.catalog.unavailable").tag("kind", "TRANSPORT").counter().count()).isEqualTo(1);
        assertThat(metrics.find("reservations.catalog.client_error").counter()).isNull();
    }

    @Test void permanentCatalogFailuresDoNotInviteRetriesAndRaiseTheirOwnCounter() {
        var rejected = handler.externalCatalog(new ExternalCatalogException(CLIENT_ERROR, 401), request);
        var invalid = handler.externalCatalog(new ExternalCatalogException(INVALID_RESPONSE, 200), request);
        for (var response : java.util.List.of(rejected, invalid)) {
            assertThat(response.getStatusCode().value()).isEqualTo(503);
            assertThat(response.getHeaders().containsKey("Retry-After")).isFalse();
        }
        assertThat(metrics.get("reservations.catalog.client_error").tag("status", "401").counter().count()).isEqualTo(1);
        assertThat(metrics.get("reservations.catalog.unavailable").tag("kind", "CLIENT_ERROR").counter().count()).isEqualTo(1);
    }

    @Test void anExhaustedRequestDeadlineIsCountedAndAnswers503WithRetryAfter() {
        var response = handler.deadline(request);
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("5");
        handler.deadline(request);
        assertThat(metrics.get("reservations.deadline.exceeded").counter().count()).isEqualTo(2);
    }
}
