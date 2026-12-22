package com.example.reservations.infrastructure.config;
import com.example.reservations.infrastructure.resilience.RequestDeadlineFilter;
import com.example.reservations.infrastructure.resilience.ResilienceConfiguration;
import com.example.reservations.infrastructure.resilience.ResilienceProperties;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import com.example.reservations.application.exception.ExternalCatalogException;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import java.time.Duration;
import static org.assertj.core.api.Assertions.*;

@ExtendWith(OutputCaptureExtension.class)
class ResilienceConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ResilienceConfiguration.class).withBean(MeterRegistry.class, SimpleMeterRegistry::new);

    @Test void defaultsAreTheValuesJustifiedInTheDesignDocument() {
        runner.run(c -> {
            assertThat(c).hasNotFailed();
            var p = c.getBean(ResilienceProperties.class);
            assertThat(p.budget().post()).isEqualTo(Duration.ofSeconds(4));
            assertThat(p.budget().put()).isEqualTo(Duration.ofMillis(4500));
            assertThat(p.budget().delete()).isEqualTo(Duration.ofSeconds(2));
            assertThat(p.catalogRetry().maxAttempts()).isEqualTo(3);
            assertThat(p.catalogRetry().initialWait()).isEqualTo(Duration.ofMillis(100));
            assertThat(p.catalogRetry().jitter()).isEqualTo(0.5);
            var catalog = p.catalogBreaker().settings();
            assertThat(catalog.timeBased()).as("H1: por conteo, para abrirse con poco tráfico").isFalse();
            assertThat(catalog.window()).isEqualTo(10);
            assertThat(catalog.minimumCalls()).isEqualTo(5);
            assertThat(catalog.failureRate()).isEqualTo(50f);
            assertThat(catalog.slowCall()).isEqualTo(Duration.ofMillis(500));
            assertThat(catalog.slowRate()).isEqualTo(80f);
            assertThat(catalog.openWait()).isEqualTo(Duration.ofSeconds(30));
            assertThat(catalog.halfOpenCalls()).isEqualTo(3);
            var redis = p.redisBreaker().settings();
            assertThat(redis.timeBased()).as("H7: por conteo, para abrirse con poco tráfico").isFalse();
            assertThat(redis.minimumCalls()).isEqualTo(5);
            assertThat(redis.window()).isEqualTo(10);
            assertThat(redis.openWait()).isEqualTo(Duration.ofSeconds(15));
            assertThat(p.redisBreaker().localTtl()).isEqualTo(Duration.ofMinutes(1));
            var broker = p.brokerBreaker().settings();
            assertThat(broker.timeBased()).isFalse();
            assertThat(broker.minimumCalls()).isEqualTo(5);
            assertThat(broker.failureRate()).isEqualTo(60f);
            assertThat(broker.openWait()).isEqualTo(Duration.ofSeconds(30));
            assertThat(p.stale().ttl()).isEqualTo(Duration.ofHours(2));
        });
    }

    @Test void everyCircuitStartsClosedAndRecoversAutomaticallyAndIsObservable() {
        runner.run(c -> {
            for (String name : new String[]{"catalogCircuitBreaker", "redisCircuitBreaker", "brokerCircuitBreaker"}) {
                var breaker = c.getBean(name, CircuitBreaker.class);
                assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
                assertThat(breaker.getCircuitBreakerConfig().isAutomaticTransitionFromOpenToHalfOpenEnabled())
                        .as("un circuito abierto nunca es permanente: " + name).isTrue();
            }
            assertThat(c).hasBean("catalogRetry");
            assertThat(c.getBean("catalogRetry", Retry.class).getRetryConfig().getMaxAttempts()).isEqualTo(3);
            var metrics = c.getBean(MeterRegistry.class);
            assertThat(metrics.get("reservations.circuit.state").tag("dependency", "catalog").gauge().value()).isZero();
            c.getBean("catalogCircuitBreaker", CircuitBreaker.class).transitionToOpenState();
            assertThat(metrics.get("reservations.circuit.state").tag("dependency", "catalog").gauge().value()).isEqualTo(2);
            assertThatThrownBy(() -> c.getBean("catalogCircuitBreaker", CircuitBreaker.class).acquirePermission())
                    .isInstanceOf(io.github.resilience4j.circuitbreaker.CallNotPermittedException.class);
            assertThat(metrics.get("reservations.circuit.rejected").tag("dependency", "catalog").counter().count()).isEqualTo(1);
        });
    }

    @Test void theDeadlineFilterRunsBeforeSecurityAndOnlyCoversTheApi() {
        runner.run(c -> {
            @SuppressWarnings("unchecked")
            var registration = (FilterRegistrationBean<RequestDeadlineFilter>) c.getBean(FilterRegistrationBean.class);
            assertThat(registration.getOrder()).isLessThan(-100); // la cadena de seguridad va en -100
            assertThat(registration.getUrlPatterns()).containsExactly("/api/*");
        });
    }

    @Test void overridesBindAndNonsenseIsRejectedAtStartup() {
        runner.withPropertyValues("reservations.resilience.catalog-breaker.open-wait=PT10S", "reservations.resilience.budget.post=PT6S",
                "reservations.resilience.stale.ttl=PT0S").run(c -> {
            var p = c.getBean(ResilienceProperties.class);
            assertThat(p.catalogBreaker().openWait()).isEqualTo(Duration.ofSeconds(10));
            assertThat(p.budget().post()).isEqualTo(Duration.ofSeconds(6));
            assertThat(p.stale().enabled()).isFalse();
        });
        for (String invalid : new String[]{
                "reservations.resilience.catalog-retry.max-attempts=0", "reservations.resilience.catalog-retry.max-attempts=9",
                "reservations.resilience.catalog-retry.jitter=1", "reservations.resilience.budget.post=PT0.1S",
                "reservations.resilience.budget.put=PT5M", "reservations.resilience.catalog-breaker.failure-rate=0",
                "reservations.resilience.catalog-breaker.minimum-calls=0", "reservations.resilience.catalog-breaker.open-wait=PT0S",
                "reservations.resilience.redis-breaker.local-ttl=PT1H", "reservations.resilience.broker-breaker.half-open-calls=0",
                "reservations.resilience.stale.capacity=0", "reservations.resilience.stale.ttl=-PT1S"}) {
            runner.withPropertyValues(invalid).run(c -> assertThat(c).as(invalid).hasFailed());
        }
    }

    /** H6: hace falta saber que un circuito se abrió, desde cuándo y con qué tasa, sin entrar al servidor. */
    @Test void everyTransitionIsLoggedCountedAndTimestamped() {
        var circuits = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger("resilience.circuit");
        var logged = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        logged.start(); circuits.addAppender(logged);
        try { everyTransition(logged); } finally { circuits.detachAppender(logged); }
    }
    private void everyTransition(ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> logged) {
        runner.run(c -> {
            var breaker = c.getBean("catalogCircuitBreaker", CircuitBreaker.class);
            var metrics = c.getBean(MeterRegistry.class);
            double before = metrics.get("reservations.circuit.last_transition.epoch").tag("dependency", "catalog").gauge().value();
            assertThat(metrics.get("reservations.circuit.failure_rate").tag("dependency", "catalog").gauge().value()).as("sin llamadas suficientes").isEqualTo(-1.0);
            breaker.transitionToOpenState();
            var opened = logged.list.getFirst();
            assertThat(opened.getLevel()).isEqualTo(ch.qos.logback.classic.Level.WARN);
            assertThat(opened.getFormattedMessage()).isEqualTo("Circuito abierto");
            assertThat(opened.getKeyValuePairs()).extracting(kv -> kv.key + "=" + kv.value)
                    .contains("event=circuit.transition", "circuit=catalog", "from=CLOSED", "to=OPEN");
            assertThat(metrics.get("reservations.circuit.transitions").tags("dependency", "catalog", "from", "CLOSED", "to", "OPEN").counter().count()).isEqualTo(1);
            assertThat(metrics.get("reservations.circuit.last_transition.epoch").tag("dependency", "catalog").gauge().value()).isGreaterThanOrEqualTo(before);
            breaker.transitionToHalfOpenState();
            breaker.transitionToClosedState();
            assertThat(logged.list.stream().filter(e -> e.getLevel() == ch.qos.logback.classic.Level.INFO)
                    .flatMap(e -> e.getKeyValuePairs().stream()).map(kv -> kv.key + "=" + kv.value))
                    .contains("from=OPEN", "to=HALF_OPEN", "from=HALF_OPEN", "to=CLOSED");
            assertThat(metrics.get("reservations.circuit.transitions").tags("dependency", "catalog", "from", "HALF_OPEN", "to", "CLOSED").counter().count()).isEqualTo(1);
        });
    }

    @Test void retriesAreCountedAsAttemptsExhaustedAndRecovered() {
        runner.run(c -> {
            var retry = c.getBean("catalogRetry", Retry.class);
            var metrics = c.getBean(MeterRegistry.class);
            assertThatThrownBy(() -> retry.executeSupplier(() -> { throw new ExternalCatalogException(ExternalCatalogException.Kind.TRANSPORT, null); }))
                    .isInstanceOf(ExternalCatalogException.class);
            assertThat(metrics.get("reservations.retry.exhausted").tag("dependency", "catalog").counter().count()).isEqualTo(1);
            assertThat(metrics.get("reservations.retry.attempts").tag("dependency", "catalog").counter().count()).as("3 intentos = 2 reintentos").isEqualTo(2);
            var calls = new AtomicInteger();
            assertThat(retry.<Boolean>executeSupplier(() -> {
                if (calls.getAndIncrement() == 0) throw new ExternalCatalogException(ExternalCatalogException.Kind.TRANSPORT, null);
                return true;
            })).isTrue();
            assertThat(metrics.get("reservations.retry.recovered").tag("dependency", "catalog").counter().count()).isEqualTo(1);
            assertThat(metrics.get("reservations.retry.exhausted").tag("dependency", "catalog").counter().count()).as("una llamada curada no es una agotada").isEqualTo(1);
        });
    }

    /** Etapa 21: la transición OPEN -> HALF_OPEN la dispara el planificador del propio circuito, en un hilo sin petición. */
    @Test void aTransitionOutsideAnyRequestStillCarriesACorrelationAndDoesNotLeakItToTheThread() throws Exception {
        var circuits = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger("resilience.circuit");
        var logged = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        logged.start(); circuits.addAppender(logged);
        try {
            runner.run(c -> {
                var breaker = c.getBean("catalogCircuitBreaker", CircuitBreaker.class);
                var thread = new Thread(() -> { breaker.transitionToOpenState(); assertThat(org.slf4j.MDC.get("correlationId")).as("no queda abierto").isNull(); });
                thread.start();
                try { thread.join(); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                org.slf4j.MDC.put("correlationId", "peticion-que-provoca");
                try { breaker.transitionToHalfOpenState(); } finally { org.slf4j.MDC.clear(); }
            });
        } finally { circuits.detachAppender(logged); }
        assertThat(logged.list).hasSize(2);
        assertThat(logged.list.get(0).getMDCPropertyMap()).containsEntry("correlationId", "none");
        assertThat(logged.list.get(1).getMDCPropertyMap()).as("si ya hay una petición, se respeta").containsEntry("correlationId", "peticion-que-provoca");
    }
}
