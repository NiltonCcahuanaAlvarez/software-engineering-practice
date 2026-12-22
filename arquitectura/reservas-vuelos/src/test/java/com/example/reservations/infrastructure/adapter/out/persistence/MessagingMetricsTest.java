package com.example.reservations.infrastructure.adapter.out.persistence;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.example.reservations.infrastructure.logging.Correlation;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Auditoría O-07b: el muestreo del outbox ya no se traga el fallo ni deja valores congelados que parezcan sanos. */
class MessagingMetricsTest {
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    private final MessagingMetrics metrics = new MessagingMetrics(db, meters, new StaticListableBeanFactory().getBeanProvider(com.example.reservations.infrastructure.adapter.out.messaging.RabbitEventPublisher.class));

    private double gauge(String name) { return meters.get("reservations.messaging." + name).gauge().value(); }

    @Test void aFailedSampleResetsEveryGaugeToTheUnknownValueCountsTheFailureAndLeavesARecordWithTheCorrelationOfItsCycle() {
        when(db.queryForObject(anyString(), eq(Long.class))).thenReturn(7L);
        metrics.refresh();
        assertThat(gauge("pending")).isEqualTo(7.0);
        assertThat(gauge("sample.epoch")).isPositive();

        var logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger("messaging.metrics");
        var lines = new ListAppender<ILoggingEvent>(); lines.start(); logger.addAppender(lines);
        try {
            when(db.queryForObject(anyString(), eq(Long.class))).thenThrow(new CannotGetJdbcConnectionException("pool agotado"));
            metrics.refresh();
        } finally { logger.detachAppender(lines); }

        // Antes quedaban en el último valor bueno (7) y OutboxAtrasado miraba un número congelado.
        for (String name : new String[]{"pending", "oldest.seconds", "dispatched", "failed", "dlq.size"}) assertThat(gauge(name)).as(name).isEqualTo(-1.0);
        assertThat(gauge("sample.epoch")).as("la muestra vieja se nota").isZero();
        assertThat(meters.get("reservations.messaging.tick.failures").tags("stage", "metrics", "category", "pool").counter().count()).isEqualTo(1);
        assertThat(lines.list).hasSize(1);
        assertThat(lines.list.getFirst().getKeyValuePairs()).extracting(kv -> kv.key + "=" + kv.value)
                .contains("event=task.failed", "task=metrics-refresh", "category=pool");
        assertThat(lines.list.getFirst().getMDCPropertyMap()).as("el ciclo abre su propia correlación").containsKey(Correlation.KEY);
        assertThat(org.slf4j.MDC.get(Correlation.KEY)).as("y no la deja abierta").isNull();
    }

    @Test void theNextSuccessfulSampleRecoversTheRealValues() {
        when(db.queryForObject(anyString(), eq(Long.class))).thenThrow(new CannotGetJdbcConnectionException("caída"));
        metrics.refresh();
        assertThat(gauge("pending")).isEqualTo(-1.0);
        when(db.queryForObject(anyString(), eq(Long.class))).thenReturn(3L);
        metrics.refresh();
        assertThat(gauge("pending")).isEqualTo(3.0);
        assertThat(gauge("sample.epoch")).isPositive();
    }
}
