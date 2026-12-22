package com.example.reservations.infrastructure.adapter.out.cache;
import com.example.reservations.infrastructure.resilience.BreakerSettings;
import com.example.reservations.infrastructure.resilience.FailurePolicies;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

class CircuitBreakingAirportExistenceCacheTest {
    private final AirportExistenceCache redis = mock(AirportExistenceCache.class);
    private final MemoryAirportExistenceCache local = new MemoryAirportExistenceCache(Clock.systemUTC(), Duration.ofMinutes(1), Duration.ofSeconds(30), 10);
    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
    private final CircuitBreaker breaker = FailurePolicies.breaker("redis",
            new BreakerSettings(false, 4, 3, 50f, Duration.ofSeconds(1), 100f, Duration.ofSeconds(30), 1), FailurePolicies::redisFailure);
    private final CircuitBreakingAirportExistenceCache cache = new CircuitBreakingAirportExistenceCache(redis, local, breaker,
            metrics.counter("reservations.cache.local_fallback"));
    private double localUses() { return metrics.get("reservations.cache.local_fallback").counter().count(); }

    @Test void whileClosedItDelegatesAndAnIsolatedErrorPropagatesSoTheResilientWrapperTurnsItIntoAMiss() {
        when(redis.get("LIM")).thenReturn(Optional.of(true));
        assertThat(cache.get("LIM")).contains(true);
        when(redis.get("CUZ")).thenThrow(new IllegalStateException("timeout"));
        assertThatThrownBy(() -> cache.get("CUZ")).isInstanceOf(IllegalStateException.class);
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(localUses()).isZero();
    }

    @Test void repeatedFailuresOpenTheCircuitAndTheLocalCopyTakesOverWithoutWaitingForRedis() {
        when(redis.get(anyString())).thenThrow(new IllegalStateException("timeout"));
        for (int i = 0; i < 3; i++) assertThatThrownBy(() -> cache.get("LIM")).isInstanceOf(IllegalStateException.class);
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        clearInvocations(redis);

        assertThat(cache.get("LIM")).isEmpty();
        cache.put("LIM", true);
        assertThat(cache.get("LIM")).contains(true);
        verifyNoInteractions(redis);
        assertThat(localUses()).isEqualTo(3); // get + put + get, nunca silencioso
    }

    @Test void explicitInvalidationAlwaysClearsTheLocalCopyEvenIfRedisFails() {
        breaker.transitionToOpenState();
        cache.put("LIM", true);
        cache.invalidate("LIM");
        assertThat(cache.get("LIM")).isEmpty();
        breaker.transitionToClosedState();
        doThrow(new IllegalStateException("down")).when(redis).invalidate("CUZ");
        local.put("CUZ", true);
        assertThatThrownBy(() -> cache.invalidate("CUZ")).isInstanceOf(IllegalStateException.class);
        assertThat(local.get("CUZ")).isEmpty();
    }

    @Test void invalidCodesAreRejectedBeforeReachingRedisAndDoNotCountAgainstTheCircuit() {
        for (int i = 0; i < 5; i++) assertThatIllegalArgumentException().isThrownBy(() -> cache.get("not a code!"));
        assertThatIllegalArgumentException().isThrownBy(() -> cache.put("passenger@example.com", true));
        assertThatIllegalArgumentException().isThrownBy(() -> cache.invalidate(null));
        verifyNoInteractions(redis);
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test void sizeAndEvictionsComeFromTheDistributedStore() {
        when(redis.size()).thenReturn(7L); when(redis.evictions()).thenReturn(3L);
        assertThat(cache.size()).isEqualTo(7);
        assertThat(cache.evictions()).isEqualTo(3);
    }

    /** H7: 24 operaciones de 250 ms con Redis colgado serían 6 s; una petición no puede esperarle a Redis más del tope. */
    @Test void aSlowRedisCannotConsumeMoreThanTheCacheCapOfOneRequestAndTheNextRequestStartsFresh() {
        when(redis.get(anyString())).thenAnswer(call -> { Thread.sleep(160); return Optional.empty(); });
        try (var scope = RequestBudget.open(Duration.ofSeconds(4), null)) {
            cache.get("LIM"); cache.get("CUZ"); // 2 × 160 ms ≥ 300 ms
            assertThat(RequestBudget.cacheAvailable()).isFalse();
            cache.put("LIM", true);                  // ya no espera a Redis: sólo la copia local
            assertThat(cache.get("LIM")).contains(true);
            cache.invalidate("LIM");
            assertThat(cache.get("LIM")).isEmpty();
        }
        verify(redis, times(2)).get(anyString());
        verify(redis, never()).put(anyString(), anyBoolean());
        verify(redis, never()).invalidate(anyString());
        assertThat(localUses()).isEqualTo(4); // put + get + invalidate + get; las dos primeras consultas sí fueron a Redis
        assertThat(breaker.getState()).as("el tope no es un fallo de Redis").isEqualTo(CircuitBreaker.State.CLOSED);

        try (var scope = RequestBudget.open(Duration.ofSeconds(4), null)) {
            cache.get("AQP");
        }
        verify(redis, times(3)).get(anyString()); // petición nueva: vuelve a consultar a Redis
    }

    @Test void withoutARequestThereIsNoCapAndRedisIsAlwaysConsulted() {
        when(redis.get(anyString())).thenReturn(Optional.empty());
        for (int i = 0; i < 10; i++) cache.get("LIM");
        verify(redis, times(10)).get("LIM");
        assertThat(localUses()).isZero();
    }

    /** Etapa 18: la copia local es una respuesta degradada y por eso deja log (limitado) además de métrica. */
    @Test void usingTheLocalCopyLeavesAThrottledWarningAndAMetric() {
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger("test.redis-local");
        var events = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        events.start(); logger.addAppender(events);
        var logged = new CircuitBreakingAirportExistenceCache(redis, local, breaker, metrics.counter("reservations.cache.local_fallback"),
                new com.example.reservations.infrastructure.resilience.ThrottledLog(logger, Duration.ofMinutes(1)));
        breaker.transitionToOpenState();
        for (int i = 0; i < 5; i++) logged.get("LIM");
        logger.detachAppender(events);
        assertThat(events.list).as("un aviso, no cinco").hasSize(1);
        assertThat(events.list.getFirst().getKeyValuePairs()).extracting(kv -> kv.key + "=" + kv.value)
                .contains("event=degraded.response", "dependency=redis");
        assertThat(localUses()).isEqualTo(5);
    }
}
