package com.example.reservations.infrastructure.resilience;

import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.application.messaging.DeliveryFailure;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.core.IntervalFunction;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Tabla de clasificación de docs/16-resiliencia.md §4, como código y en un solo lugar. Lo que no se registra se ignora
 * (ni éxito ni fallo para el circuito).
 */
public final class FailurePolicies {
    private static final Set<Integer> RETRYABLE_SERVER_STATUS = Set.of(502, 503, 504);
    private FailurePolicies() {}

    /** La única decisión sobre un fallo del catálogo: de ella derivan el circuito y el reintento. */
    public static FailureClass classifyCatalog(Throwable t) {
        if (!(t instanceof ExternalCatalogException e)) return FailureClass.PERMANENT; // ni cuenta ni se reintenta
        return switch (e.kind()) {
            case TRANSPORT -> FailureClass.TRANSIENT;
            case SERVER_ERROR -> e.upstreamStatus() != null && RETRYABLE_SERVER_STATUS.contains(e.upstreamStatus())
                    ? FailureClass.TRANSIENT : FailureClass.UNHEALTHY; // 500: suele ser determinista
            case INVALID_RESPONSE -> FailureClass.UNHEALTHY;
            case CLIENT_ERROR -> Integer.valueOf(429).equals(e.upstreamStatus()) ? FailureClass.UNHEALTHY : FailureClass.PERMANENT;
            case SATURATED, CIRCUIT_OPEN, DEADLINE -> FailureClass.LOCAL;
        };
    }

    /** ¿Indica mala salud del catálogo? Un 404/4xx propio, el bulkhead, el circuito y el plazo no cuentan. */
    public static boolean catalogFailure(Throwable t) { return classifyCatalog(t).countsForCircuit(); }

    /** Sólo fallos transitorios del GET. 500, 429, 4xx, respuestas inválidas, plazo agotado y circuito abierto no se reintentan. */
    public static boolean catalogRetryable(Throwable t) { return classifyCatalog(t).retryable(); }

    /** Redis: todo error de E/S cuenta; un código inválido es un error nuestro. No se reintenta (un miss es más barato). */
    public static FailureClass classifyRedis(Throwable t) {
        return t instanceof RuntimeException && !(t instanceof IllegalArgumentException) ? FailureClass.TRANSIENT : FailureClass.PERMANENT;
    }
    public static boolean redisFailure(Throwable t) { return classifyRedis(t).countsForCircuit(); }

    /**
     * Broker: lo transitorio o desconocido cuenta; un mensaje no decodificable es del mensaje y un circuito abierto es una
     * decisión local. El "reintento" del broker es el outbox durable, no un reintento en proceso.
     */
    public static FailureClass classifyBroker(Throwable t) {
        if (t instanceof DeliveryFailure f) {
            return switch (f.kind()) {
                case TRANSIENT, UNKNOWN -> FailureClass.TRANSIENT;
                case PERMANENT -> FailureClass.PERMANENT;
                case UNAVAILABLE -> FailureClass.LOCAL;
            };
        }
        return t instanceof RuntimeException ? FailureClass.TRANSIENT : FailureClass.PERMANENT;
    }
    public static boolean brokerFailure(Throwable t) { return classifyBroker(t).countsForCircuit(); }

    public static CircuitBreaker breaker(String name, BreakerSettings s, Predicate<Throwable> failure) {
        var config = CircuitBreakerConfig.custom()
                .slidingWindowType(s.timeBased() ? CircuitBreakerConfig.SlidingWindowType.TIME_BASED
                        : CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(s.window())
                .minimumNumberOfCalls(s.minimumCalls())
                .failureRateThreshold(s.failureRate())
                .slowCallDurationThreshold(s.slowCall())
                .slowCallRateThreshold(s.slowRate())
                .waitDurationInOpenState(s.openWait())
                .permittedNumberOfCallsInHalfOpenState(s.halfOpenCalls())
                // Un circuito abierto no puede ser permanente: pasa solo a semiabierto, sin esperar tráfico ni intervención.
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .recordException(failure)
                .ignoreException(failure.negate())
                .build();
        return CircuitBreaker.of(name, config);
    }

    public static io.github.resilience4j.retry.Retry retry(String name, ResilienceProperties.CatalogRetry r) {
        var config = RetryConfig.<Boolean>custom()
                .maxAttempts(r.maxAttempts())
                .intervalFunction(IntervalFunction.ofExponentialRandomBackoff(r.initialWait(), r.multiplier(), r.jitter(), r.maxWait()))
                .retryOnException(FailurePolicies::catalogRetryable)
                .build();
        return io.github.resilience4j.retry.Retry.of(name, config);
    }
}
