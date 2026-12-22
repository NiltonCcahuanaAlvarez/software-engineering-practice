package com.example.reservations.infrastructure.config;
import com.example.reservations.infrastructure.adapter.out.cache.*;
import com.example.reservations.infrastructure.resilience.ResilienceConfiguration;
import com.example.reservations.infrastructure.resilience.ResilienceProperties;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.time.Clock;
import java.time.Duration;
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AirportCacheProperties.class)
@Import({AirportRedisConfiguration.class, ResilienceConfiguration.class})
public class AirportCacheConfiguration {
    @Bean AirportExistenceCache airportExistenceCache(AirportCacheProperties properties, Clock clock,
            ObjectProvider<StringRedisTemplate> redis, ObjectProvider<MeterRegistry> registries,
            ResilienceProperties resilience, @Qualifier("redisCircuitBreaker") CircuitBreaker redisBreaker) {
        MeterRegistry metrics = registries.getIfAvailable(SimpleMeterRegistry::new);
        AirportExistenceCache storage;
        if (properties.redisEnabled()) {
            AirportExistenceCache distributed = new RedisAirportExistenceCache(redis.getObject(), properties.namespace(),
                    properties.positiveTtl(), properties.negativeTtl(), properties.capacity());
            // Copia local sólo mientras el circuito de Redis esté abierto; vigencia corta para no desviarse del catálogo.
            Duration localTtl = resilience.redisBreaker().localTtl();
            AirportExistenceCache local = new MemoryAirportExistenceCache(clock,
                    min(properties.positiveTtl(), localTtl), min(properties.negativeTtl(), localTtl), properties.capacity());
            storage = new CircuitBreakingAirportExistenceCache(distributed, local, redisBreaker,
                    metrics.counter("reservations.cache.local_fallback", "cache", "airport_existence"),
                    new com.example.reservations.infrastructure.resilience.ThrottledLog(
                            org.slf4j.LoggerFactory.getLogger("resilience.fallback"), Duration.ofMinutes(1)));
        } else {
            storage = new MemoryAirportExistenceCache(clock, properties.positiveTtl(), properties.negativeTtl(), properties.capacity());
        }
        return new ResilientAirportExistenceCache(storage, metrics, properties.redisEnabled() ? "redis" : "memory");
    }
    private static Duration min(Duration a, Duration b) { return a.compareTo(b) <= 0 ? a : b; }
}
