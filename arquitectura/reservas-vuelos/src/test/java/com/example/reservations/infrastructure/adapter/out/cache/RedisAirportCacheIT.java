package com.example.reservations.infrastructure.adapter.out.cache;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import java.time.Duration;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RedisAirportCacheIT {
    GenericContainer<?> container;
    LettuceConnectionFactory factory;
    StringRedisTemplate redis;
    String namespace;
    @BeforeAll void start() {
        String configured = System.getenv("TEST_REDIS_PORT");
        String host = "127.0.0.1";
        int port;
        if (configured == null) {
            container = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine")).withExposedPorts(6379);
            container.start(); host = container.getHost(); port = container.getMappedPort(6379);
        } else port = Integer.parseInt(configured);
        factory = new LettuceConnectionFactory(host, port); factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory);
    }
    @BeforeEach void prefix() { namespace = "cache-test-" + UUID.randomUUID(); }
    @AfterEach void cleanup() { redis.delete(List.of("{" + namespace + "}:values", "{" + namespace + "}:expiry")); }
    @AfterAll void close() { if (factory != null) factory.destroy(); if (container != null) container.stop(); }
    RedisAirportExistenceCache cache(Duration positive, Duration negative, int capacity) {
        return new RedisAirportExistenceCache(redis, namespace, positive, negative, capacity);
    }
    @Test void entriesAreSharedBoundedAndContainOnlyCodesAndBooleans() {
        var first = cache(Duration.ofSeconds(30), Duration.ofSeconds(5), 2);
        var second = cache(Duration.ofSeconds(30), Duration.ofSeconds(5), 2);
        first.put("LIM", true); first.put("CUZ", false);
        assertThat(second.get("LIM")).contains(true); assertThat(second.get("CUZ")).contains(false);
        first.put("AQP", true);
        assertThat(second.get("CUZ")).isEmpty();
        assertThat(second.size()).isEqualTo(2);
        Map<Object, Object> stored = redis.opsForHash().entries("{" + namespace + "}:values");
        assertThat(stored).containsOnly(entry("LIM", "1"), entry("AQP", "1"));
        second.invalidate("LIM");
        assertThat(first.get("LIM")).isEmpty();
        assertThat(first.evictions()).isEqualTo(1);
    }
    @Test void negativeTtlExpiresWithoutExtendingPositiveTtl() {
        var cache = cache(Duration.ofSeconds(5), Duration.ofMillis(100), 2);
        cache.put("LIM", true); cache.put("CUZ", false);
        await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(cache.get("CUZ")).isEmpty());
        assertThat(cache.get("LIM")).contains(true);
        assertThat(cache.evictions()).isEqualTo(1);
    }
    @Test void partialRedisEvictionNeverServesAnEntryWithoutExpiryMetadata() {
        var cache = cache(Duration.ofSeconds(5), Duration.ofSeconds(1), 2);
        cache.put("LIM", true);
        redis.delete("{" + namespace + "}:expiry");
        assertThat(cache.get("LIM")).isEmpty();
        assertThat(cache.size()).isZero();
    }
}
