package com.example.reservations.infrastructure.adapter.in.rest;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.infrastructure.observability.ErrorCodes;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;

/**
 * Auditoría de la etapa 20 (O-03, O-04, O-10, O-13): lo que el manejador de errores deja registrado y contado. Son las pruebas de
 * detección de la auditoría convertidas en permanentes: fallaban con el comportamiento anterior.
 */
class ReservationExceptionHandlerObservabilityTest {
    private final ch.qos.logback.classic.Logger logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(ReservationExceptionHandler.class);
    private final ListAppender<ILoggingEvent> lines = new ListAppender<>();
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private ReservationExceptionHandler handler;
    private MockHttpServletRequest servlet;
    private ServletWebRequest request;

    @BeforeEach void attach() {
        lines.start(); logger.addAppender(lines);
        var factory = new StaticListableBeanFactory(); factory.addBean("m", meters);
        handler = new ReservationExceptionHandler(factory.getBeanProvider(io.micrometer.core.instrument.MeterRegistry.class));
        servlet = new MockHttpServletRequest("POST", "/api/v1/reservas");
        request = new ServletWebRequest(servlet);
    }
    @AfterEach void detach() { logger.detachAppender(lines); }

    private static Map<String, Object> fields(ILoggingEvent e) {
        var m = new java.util.LinkedHashMap<String, Object>(); e.getKeyValuePairs().forEach(kv -> m.put(kv.key, kv.value)); return m;
    }

    @Test void aDatabaseOutageWritesOneRecordPerMinuteNotOnePerRequestAndCountsEveryOne() {
        for (int i = 0; i < 100; i++) handler.databaseUnavailable(new org.springframework.dao.QueryTimeoutException("x"), request);
        assertThat(lines.list.size()).as("100 peticiones con la base caída escribieron %d líneas", lines.list.size()).isEqualTo(1);
        assertThat(fields(lines.list.getFirst())).containsEntry("dependency", "database").containsEntry("category", "timeout");
        assertThat(meters.get("reservations.persistence.unavailable").tags("operation", "write", "category", "timeout").counter().count())
                .as("el contador sí cuenta las 100").isEqualTo(100);
    }

    @Test void anExpiredCatalogCredentialIsAnErrorForAPersonAndIsNotRepeatedPerRequest() {
        for (int i = 0; i < 100; i++) handler.externalCatalog(new ExternalCatalogException(ExternalCatalogException.Kind.CLIENT_ERROR, 401), request);
        assertThat(lines.list).hasSize(1);
        assertThat(lines.list.getFirst().getLevel()).as("su alerta es page: el registro es ERROR (O-13)").isEqualTo(ch.qos.logback.classic.Level.ERROR);
        assertThat(fields(lines.list.getFirst())).containsEntry("outcome", "client_error").containsEntry("upstream_status", "401");
        assertThat(meters.get("reservations.catalog.client_error").tag("status", "401").counter().count()).isEqualTo(100);
    }

    @Test void aFailedWriteLeavesARecordWithItsCauseAndAMetricAndIsNotAnInternalError() {
        var response = handler.unavailable(new com.example.reservations.domain.exception.PersistenceException(new java.net.ConnectException("conexion")), request);
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(lines.list).hasSize(1);
        assertThat(fields(lines.list.getFirst())).containsEntry("dependency", "database").containsEntry("outcome", "write_failed")
                .containsEntry("category", "connection").containsEntry("errorClass", "PersistenceException");
        assertThat(meters.get("reservations.persistence.unavailable").tags("operation", "write", "category", "connection").counter().count()).isEqualTo(1);
    }

    @Test void theExhaustedDeadlineLeavesARecordAndTheSuppressedCountOnTheNextOne() {
        handler.deadline(request);
        handler.deadline(request);
        assertThat(lines.list).as("el segundo se suprime dentro del minuto").hasSize(1);
        assertThat(fields(lines.list.getFirst())).containsEntry("event", "request.deadline");
        assertThat(meters.get("reservations.deadline.exceeded").counter().count()).isEqualTo(2);
    }

    @Test void everyErrorResponseCarriesItsApplicationCodeToTheAccessLineAndToTwoMetrics() {
        handler.stale(new com.example.reservations.domain.exception.VersionConflictException(), request);
        assertThat(ErrorCodes.of(servlet)).isEqualTo("REVISION_DESACTUALIZADA");
        assertThat(meters.get("reservations.errors").tag("codigo", "REVISION_DESACTUALIZADA").counter().count()).isEqualTo(1);
        handler.deadline(request);
        assertThat(ErrorCodes.of(servlet)).as("el último código gana").isEqualTo("PLAZO_AGOTADO");
    }

    /** Un 500 escribe el tipo, la causa raíz y 6 líneas de la traza; nunca el mensaje ni el Throwable (puede traer SQL o datos). */
    @Test void anInternalErrorNamesItsClassesAndFramesButNeverItsMessage() {
        handler.unexpected(new IllegalStateException("SELECT * FROM pasajero WHERE documento='123'", new RuntimeException("causa con datos")), request);
        var line = lines.list.getFirst();
        assertThat(line.getLevel()).isEqualTo(ch.qos.logback.classic.Level.ERROR);
        assertThat(fields(line)).containsEntry("event", "error.unexpected").containsEntry("errorClass", "java.lang.IllegalStateException");
        assertThat(line.getThrowableProxy()).isNull();
        assertThat(line.getFormattedMessage() + fields(line)).doesNotContain("SELECT").doesNotContain("documento").doesNotContain("causa con datos");
    }
}
