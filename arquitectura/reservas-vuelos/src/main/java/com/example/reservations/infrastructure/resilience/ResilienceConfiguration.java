package com.example.reservations.infrastructure.resilience;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

/** Circuitos y reintentos sin anotaciones ni AOP: se componen de forma explícita en los adaptadores. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ResilienceProperties.class)
public class ResilienceConfiguration {
    private static final Logger CIRCUITS = LoggerFactory.getLogger("resilience.circuit");

    @Bean
    FilterRegistrationBean<RequestDeadlineFilter> requestDeadlineFilter(ResilienceProperties p) {
        var registration = new FilterRegistrationBean<>(new RequestDeadlineFilter(p));
        registration.addUrlPatterns("/api/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 5); // antes de la cadena de seguridad
        return registration;
    }

    @Bean("catalogCircuitBreaker")
    CircuitBreaker catalogCircuitBreaker(ResilienceProperties p, ObjectProvider<MeterRegistry> registries) {
        return observed("catalog", FailurePolicies.breaker("catalog", p.catalogBreaker().settings(), FailurePolicies::catalogFailure),
                registries.getIfAvailable(SimpleMeterRegistry::new));
    }

    @Bean("redisCircuitBreaker")
    CircuitBreaker redisCircuitBreaker(ResilienceProperties p, ObjectProvider<MeterRegistry> registries) {
        return observed("redis", FailurePolicies.breaker("redis", p.redisBreaker().settings(), FailurePolicies::redisFailure),
                registries.getIfAvailable(SimpleMeterRegistry::new));
    }

    @Bean("brokerCircuitBreaker")
    CircuitBreaker brokerCircuitBreaker(ResilienceProperties p, ObjectProvider<MeterRegistry> registries) {
        return observed("broker", FailurePolicies.breaker("broker", p.brokerBreaker().settings(), FailurePolicies::brokerFailure),
                registries.getIfAvailable(SimpleMeterRegistry::new));
    }

    @Bean("catalogRetry")
    Retry catalogRetry(ResilienceProperties p, ObjectProvider<MeterRegistry> registries) {
        return observed("catalog", FailurePolicies.retry("catalog", p.catalogRetry()), registries.getIfAvailable(SimpleMeterRegistry::new));
    }

    /**
     * Reintentos: cuántos se hacen, cuántas llamadas se agotaron sin éxito y cuántas se curaron gracias a reintentar
     * (auditoría H6). Un reintento que se agota es la señal temprana de una dependencia enferma.
     */
    static Retry observed(String name, Retry retry, MeterRegistry registry) {
        Counter attempts = registry.counter("reservations.retry.attempts", "dependency", name);
        Counter exhausted = registry.counter("reservations.retry.exhausted", "dependency", name);
        Counter recovered = registry.counter("reservations.retry.recovered", "dependency", name);
        retry.getEventPublisher().onRetry(event -> attempts.increment());
        retry.getEventPublisher().onError(event -> exhausted.increment());
        retry.getEventPublisher().onSuccess(event -> { if (event.getNumberOfRetryAttempts() > 0) recovered.increment(); });
        return retry;
    }

    /**
     * Visibilidad completa de un circuito (auditoría H6): estado (0 cerrado, 1 semiabierto, 2 abierto), instante de la
     * última transición (para saber hace cuánto), tasas de fallos y de llamadas lentas de la ventana (-1 si aún no hay
     * suficientes llamadas), llamadas rechazadas y un registro por cada transición con el motivo numérico.
     */
    static CircuitBreaker observed(String name, CircuitBreaker breaker, MeterRegistry registry) {
        var lastTransition = new AtomicLong(Instant.now().getEpochSecond());
        Gauge.builder("reservations.circuit.state", breaker, b -> switch (b.getState()) {
            case HALF_OPEN -> 1;
            case OPEN, FORCED_OPEN -> 2;
            default -> 0;
        }).tag("dependency", name).description("0=cerrado, 1=semiabierto, 2=abierto").register(registry);
        Gauge.builder("reservations.circuit.last_transition.epoch", lastTransition, AtomicLong::get)
                .tag("dependency", name).description("Segundos desde la época de la última transición del circuito").register(registry);
        Gauge.builder("reservations.circuit.failure_rate", breaker, b -> b.getMetrics().getFailureRate())
                .tag("dependency", name).description("% de fallos en la ventana; -1 si faltan llamadas").register(registry);
        Gauge.builder("reservations.circuit.slow_call_rate", breaker, b -> b.getMetrics().getSlowCallRate())
                .tag("dependency", name).description("% de llamadas lentas en la ventana; -1 si faltan llamadas").register(registry);
        Counter rejected = registry.counter("reservations.circuit.rejected", "dependency", name);
        breaker.getEventPublisher().onCallNotPermitted(event -> rejected.increment());
        breaker.getEventPublisher().onStateTransition(event -> {
            var from = event.getStateTransition().getFromState();
            var to = event.getStateTransition().getToState();
            lastTransition.set(Instant.now().getEpochSecond());
            // La transición OPEN -> HALF_OPEN la dispara el planificador del propio circuito, no una petición: sin correlación el registro
            // salía sin ella. Si ya hay una (la petición que provocó la transición) se respeta; si no, el valor literal "none".
            try (var correlation = com.example.reservations.infrastructure.logging.Correlation.openIfAbsent(com.example.reservations.infrastructure.logging.Correlation.NONE)) {
                registry.counter("reservations.circuit.transitions", "dependency", name, "from", from.name(), "to", to.name()).increment();
                // Abrirse es un incidente (WARN); volver a cerrarse o pasar a semiabierto es la recuperación (INFO).
                if (to == CircuitBreaker.State.OPEN) {
                    CIRCUITS.atWarn().addKeyValue("event", "circuit.transition").addKeyValue("circuit", name)
                            .addKeyValue("from", from.name()).addKeyValue("to", to.name())
                            .addKeyValue("failure_rate", breaker.getMetrics().getFailureRate())
                            .addKeyValue("slow_rate", breaker.getMetrics().getSlowCallRate()).log("Circuito abierto");
                } else {
                    CIRCUITS.atInfo().addKeyValue("event", "circuit.transition").addKeyValue("circuit", name)
                            .addKeyValue("from", from.name()).addKeyValue("to", to.name()).log("Circuito cambió de estado");
                }
            }
        });
        return breaker;
    }
}
