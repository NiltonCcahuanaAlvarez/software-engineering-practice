package com.example.reservations.infrastructure.adapter.in.scheduling;
import com.example.reservations.application.messaging.NotificationConsumerService;
import com.example.reservations.application.messaging.NotificationWorker;
import com.example.reservations.application.messaging.OutboxDispatcherService;
import com.example.reservations.application.messaging.RetryPolicy;
import com.example.reservations.application.port.out.DispatchStore;
import com.example.reservations.application.port.out.EventCodec;
import com.example.reservations.application.port.out.EventPublicationPort;
import com.example.reservations.application.port.out.NotificationEffect;
import com.example.reservations.application.port.out.NotificationInbox;
import com.example.reservations.infrastructure.adapter.in.messaging.RabbitNotificationConsumer;
import com.example.reservations.infrastructure.adapter.out.messaging.JsonEventCodec;
import com.example.reservations.infrastructure.adapter.out.messaging.RabbitEventPublisher;
import com.example.reservations.infrastructure.config.MessagingProperties;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import java.time.Clock;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Auditoría H6: antes `catch (RuntimeException ignored)`: un ciclo que fallaba cada 5 s no dejaba ningún rastro. */
class MessagingSchedulerTest {
    private final MeterRegistry metrics = new SimpleMeterRegistry();
    private final DispatchStore store = mock(DispatchStore.class);
    private final NotificationInbox inbox = mock(NotificationInbox.class);
    private final OutboxDispatcherService dispatcher = new OutboxDispatcherService(store, mock(EventPublicationPort.class), Clock.systemUTC(), new RetryPolicy(() -> 0.5));
    private final NotificationWorker worker = new NotificationWorker(inbox, mock(NotificationEffect.class), mock(EventCodec.class), Clock.systemUTC(), new RetryPolicy(() -> 0.5));

    private static <T> org.springframework.beans.factory.ObjectProvider<T> provider(Class<T> type, T bean) {
        var factory = new StaticListableBeanFactory();
        if (bean != null) factory.addBean("bean", bean);
        return factory.getBeanProvider(type);
    }
    private MessagingScheduler scheduler(RabbitNotificationConsumer consumer) {
        return new MessagingScheduler(dispatcher, worker, provider(RabbitNotificationConsumer.class, consumer), provider(MeterRegistry.class, metrics));
    }
    private double failures(String stage) {
        return metrics.get("reservations.messaging.tick.failures").tag("stage", stage).tag("category", "defect").counter().count();
    }

    @Test void aFailingDispatcherIsCountedAndDoesNotStopTheTick() {
        when(store.claim(any(), any())).thenThrow(new IllegalStateException("base de datos caída"));
        var scheduler = scheduler(null);
        assertThatCode(scheduler::dispatchTick).doesNotThrowAnyException();
        assertThatCode(scheduler::dispatchTick).doesNotThrowAnyException();
        assertThat(failures("dispatch")).isEqualTo(2);
    }

    @Test void aFailingWorkerIsCountedSeparatelyFromTheDispatcher() {
        when(inbox.claim(any(), any())).thenThrow(new IllegalStateException("base de datos caída"));
        var codec = new JsonEventCodec(JsonMapper.builder().findAndAddModules().build());
        var broker = new RabbitEventPublisher(new MessagingProperties(true, true, "127.0.0.1", 1, "v", "u", "p", false, 200, 300), codec);
        var consumer = new RabbitNotificationConsumer(broker, new NotificationConsumerService(inbox, codec, Clock.systemUTC()), Clock.systemUTC());
        scheduler(consumer).workTick();
        assertThat(failures("worker")).isEqualTo(1);
        assertThat(metrics.find("reservations.messaging.tick.failures").tag("stage", "dispatch").counter()).as("el despachador no falló").isNull();
    }

    @Test void aHealthyTickLeavesNoFailureMetrics() {
        var healthy = scheduler(null);
        healthy.dispatchTick(); healthy.consumeTick(); healthy.workTick();
        assertThat(metrics.find("reservations.messaging.tick.failures").counters()).isEmpty();
    }

    /** Auditoría H12: cada etapa es una tarea programada propia; una etapa lenta no puede retener a las otras en un único hilo. */
    @Test void everyStageIsItsOwnScheduledTaskAndThePoolHasAThreadForEach() throws Exception {
        long scheduled = java.util.Arrays.stream(MessagingScheduler.class.getDeclaredMethods())
                .filter(m -> m.isAnnotationPresent(org.springframework.scheduling.annotation.Scheduled.class)).count();
        assertThat(scheduled).isEqualTo(MessagingScheduler.TASKS);
        var properties = new java.util.Properties();
        try (var in = MessagingSchedulerTest.class.getResourceAsStream("/application.properties")) { properties.load(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8)); }
        assertThat(Integer.parseInt(properties.getProperty("spring.task.scheduling.pool.size"))).isGreaterThanOrEqualTo(MessagingScheduler.TASKS);
    }

    @Test void aDispatcherStuckOnASlowBrokerDoesNotDelayTheInboxWorker() throws Exception {
        var release = new java.util.concurrent.CountDownLatch(1);
        var entered = new java.util.concurrent.CountDownLatch(1);
        when(store.claim(any(), any())).thenAnswer(call -> { entered.countDown(); release.await(10, java.util.concurrent.TimeUnit.SECONDS); return java.util.Optional.empty(); });
        var codec = new JsonEventCodec(JsonMapper.builder().findAndAddModules().build());
        var broker = new RabbitEventPublisher(new MessagingProperties(true, true, "127.0.0.1", 1, "v", "u", "p", false, 200, 300), codec);
        var consumer = new RabbitNotificationConsumer(broker, new NotificationConsumerService(inbox, codec, Clock.systemUTC()), Clock.systemUTC());
        var scheduler = scheduler(consumer);
        var pool = new org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler();
        pool.setPoolSize(MessagingScheduler.TASKS); pool.initialize();
        try {
            pool.execute(scheduler::dispatchTick);
            assertThat(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var workerRan = new java.util.concurrent.CountDownLatch(1);
            when(inbox.claim(any(), any())).thenAnswer(call -> { workerRan.countDown(); return java.util.Optional.empty(); });
            pool.execute(scheduler::workTick);
            assertThat(workerRan.await(5, java.util.concurrent.TimeUnit.SECONDS)).as("el trabajador corrió con el despachador bloqueado").isTrue();
        } finally { release.countDown(); pool.shutdown(); }
        assertThat(pool.getScheduledThreadPoolExecutor().awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        assertThat(metrics.find("reservations.messaging.tick.failures").counters()).as("ninguna etapa falló").isEmpty();
    }

    /** docs/19 §1.4: la tarea no nace de una petición; cada ciclo abre su propia correlación y la limpia al terminar. */
    @Test void everyCycleRunsInsideItsOwnCorrelationAndLeavesTheThreadClean() {
        var seen = new java.util.ArrayList<String>();
        when(store.claim(any(), any())).thenAnswer(call -> { seen.add(org.slf4j.MDC.get("correlationId")); return java.util.Optional.empty(); });
        var scheduler = scheduler(null);
        scheduler.dispatchTick(); scheduler.dispatchTick();
        assertThat(seen).hasSize(2).doesNotContainNull().doesNotHaveDuplicates();
        assertThat(java.util.UUID.fromString(seen.getFirst())).isNotNull();
        assertThat(org.slf4j.MDC.get("correlationId")).isNull();
    }

    @Test void everyTaskRecordsItsDurationWithAClosedSetOfTaskNames() {
        var scheduler = scheduler(null);
        scheduler.dispatchTick();
        assertThat(metrics.get("reservations.scheduler.duration").tag("task", "outbox-dispatch").timer().count()).isEqualTo(1);
    }
}
