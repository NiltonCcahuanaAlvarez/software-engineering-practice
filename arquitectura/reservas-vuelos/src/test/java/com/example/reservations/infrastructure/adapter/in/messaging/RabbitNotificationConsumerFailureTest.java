package com.example.reservations.infrastructure.adapter.in.messaging;
import com.example.reservations.application.messaging.NotificationConsumerService;
import com.example.reservations.application.port.out.NotificationInbox;
import com.example.reservations.infrastructure.adapter.out.messaging.JsonEventCodec;
import com.example.reservations.infrastructure.adapter.out.messaging.RabbitEventPublisher;
import com.example.reservations.infrastructure.config.MessagingProperties;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** Auditoría H6: el consumidor ya no se traga los fallos de cada ciclo, y su espera entre intentos sigue respetándose. */
class RabbitNotificationConsumerFailureTest {
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-11-07T00:00:00Z"));
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now.get(); }
    };
    private final JsonEventCodec codec = new JsonEventCodec(JsonMapper.builder().findAndAddModules().build());
    /** Broker inexistente (puerto 1): el fallo es inmediato y no necesita infraestructura. */
    private final RabbitEventPublisher unreachableBroker = new RabbitEventPublisher(
            new MessagingProperties(true, true, "127.0.0.1", 1, "v", "u", "p", false, 200, 300), codec);
    private final NotificationConsumerService service = new NotificationConsumerService(mock(NotificationInbox.class), codec, clock);

    @Test void everyFailedCycleIsReportedToTheObserverAndTheBackoffStillApplies() {
        List<Exception> failures = new ArrayList<>();
        var consumer = new RabbitNotificationConsumer(unreachableBroker, service, clock, failures::add);
        consumer.poll(10);
        assertThat(failures).hasSize(1);
        consumer.poll(10); // dentro de la espera: ni se intenta ni se reporta otra vez (sin reintento en caliente)
        assertThat(failures).hasSize(1);
        now.set(now.get().plus(Duration.ofSeconds(5)));
        consumer.poll(10);
        assertThat(failures).hasSize(2);
    }

    @Test void anObserverThatFailsNeverBreaksTheConsumerCycle() {
        var consumer = new RabbitNotificationConsumer(unreachableBroker, service, clock, error -> { throw new IllegalStateException("observador roto"); });
        assertThatCode(() -> consumer.poll(10)).doesNotThrowAnyException();
    }

    @Test void theOriginalConstructorStillWorks() {
        assertThatCode(() -> new RabbitNotificationConsumer(unreachableBroker, service, clock).poll(10)).doesNotThrowAnyException();
    }

    /** H11: la espera entre ciclos fallidos varía ±20 % (2 s → entre 1,6 y 2,4 s) y nunca supera los 60 s. */
    @Test void theWaitBetweenFailedCyclesIsJitteredAndCapped() {
        List<Exception> early = new ArrayList<>(), late = new ArrayList<>();
        var shortest = new RabbitNotificationConsumer(unreachableBroker, service, clock, early::add, () -> 0.0);
        var longest = new RabbitNotificationConsumer(unreachableBroker, service, clock, late::add, () -> 1.0);
        shortest.poll(10); longest.poll(10);
        now.set(now.get().plusMillis(1_700)); // 1,7 s: pasó la espera más corta (1,6 s), no la más larga (2,4 s)
        shortest.poll(10); longest.poll(10);
        assertThat(early).as("con jitter mínimo ya reintenta").hasSize(2);
        assertThat(late).as("con jitter máximo todavía espera").hasSize(1);

        // Techo: tras muchos fallos la espera base es de 60 s y, con jitter máximo, jamás pasa de 60 s.
        List<Exception> capped = new ArrayList<>();
        var worst = new RabbitNotificationConsumer(unreachableBroker, service, clock, capped::add, () -> 1.0);
        for (int i = 0; i < 8; i++) { worst.poll(10); now.set(now.get().plusSeconds(61)); }
        assertThat(capped).as("cada 61 s siempre toca reintentar: la espera tiene techo de 60 s").hasSize(8);
    }

    /** H9: sólo lo ajeno a la infraestructura puede considerarse mensaje venenoso. */
    @Test void onlyFailuresUnrelatedToInfrastructureCanMakeAMessagePoisonous() {
        for (Throwable outage : new Throwable[]{new org.springframework.dao.QueryTimeoutException("t"),
                new org.springframework.jdbc.CannotGetJdbcConnectionException("pool", new java.sql.SQLException("x")),
                new org.springframework.orm.jpa.JpaSystemException(new RuntimeException(new java.sql.SQLException("reset", "08006"))),
                new java.io.IOException("canal"), new com.rabbitmq.client.AlreadyClosedException(new com.rabbitmq.client.ShutdownSignalException(true, false, null, null))})
            assertThat(RabbitNotificationConsumer.infrastructureFailure(outage)).as(outage.getClass().getSimpleName()).isTrue();
        for (Throwable deterministic : new Throwable[]{new IllegalStateException("bug"), new IllegalArgumentException("INVALID_EVENT"),
                new org.springframework.dao.DataIntegrityViolationException("dup"), new NullPointerException()})
            assertThat(RabbitNotificationConsumer.infrastructureFailure(deterministic)).as(deterministic.getClass().getSimpleName()).isFalse();
        assertThat(RabbitNotificationConsumer.POISON_ATTEMPTS).isEqualTo(5);
    }
}
