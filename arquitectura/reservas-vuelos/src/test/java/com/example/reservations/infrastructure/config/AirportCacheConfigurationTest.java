package com.example.reservations.infrastructure.config;
import com.example.reservations.infrastructure.adapter.out.cache.AirportExistenceCache;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import java.time.Clock;
import static org.assertj.core.api.Assertions.*;

class AirportCacheConfigurationTest {
    ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(AirportCacheConfiguration.class)
            .withBean(Clock.class, Clock::systemUTC).withBean(MeterRegistry.class, SimpleMeterRegistry::new);
    @Test void defaultsToMemoryWithoutAnyRedisConnectionFactory() {
        runner.run(c -> {
            assertThat(c).hasNotFailed().doesNotHaveBean(RedisConnectionFactory.class);
            var cache = c.getBean(AirportExistenceCache.class);
            cache.put("LIM", true); assertThat(cache.get("LIM")).contains(true);
        });
    }
    @Test void enabledButUnavailableRedisDoesNotPreventStartupOrPropagateCacheErrors() {
        runner.withPropertyValues("reservations.airport-cache.redis-enabled=true", "spring.data.redis.host=127.0.0.1",
                "spring.data.redis.port=1", "spring.data.redis.connect-timeout=100ms", "spring.data.redis.timeout=100ms")
                .run(c -> {
                    assertThat(c).hasNotFailed();
                    var cache = c.getBean(AirportExistenceCache.class);
                    assertThat(cache.get("LIM")).isEmpty();
                    assertThatCode(() -> cache.put("LIM", true)).doesNotThrowAnyException();
                    assertThatCode(() -> cache.invalidate("LIM")).doesNotThrowAnyException();
                    assertThat(c.getBean(MeterRegistry.class).get("reservations.cache.errors").counter().count()).isEqualTo(3);
                });
    }
    @Test void invalidLimitsCannotCreateAnUnboundedCache() {
        for (String value : new String[]{"capacity=0", "capacity=10001", "positive-ttl=PT0S", "positive-ttl=PT2H",
                "negative-ttl=PT6M", "namespace=bad namespace"}) {
            runner.withPropertyValues("reservations.airport-cache." + value).run(c -> assertThat(c).hasFailed());
        }
    }

    /** H7: por defecto Lettuce encola sin límite los comandos mientras reconecta; aquí deben rechazarse y la cola estar acotada. */
    @Test void redisClientRejectsCommandsWhileDisconnectedAndHasABoundedQueue() {
        runner.withPropertyValues("reservations.airport-cache.redis-enabled=true", "spring.data.redis.host=127.0.0.1", "spring.data.redis.port=1")
                .run(c -> {
                    var options = c.getBean(org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory.class)
                            .getClientConfiguration().getClientOptions().orElseThrow();
                    assertThat(options.getDisconnectedBehavior()).isEqualTo(io.lettuce.core.ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
                    assertThat(options.getRequestQueueSize()).isEqualTo(256);
                });
    }
}
