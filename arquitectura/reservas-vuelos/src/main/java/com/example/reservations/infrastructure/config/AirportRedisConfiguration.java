package com.example.reservations.infrastructure.config;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.connection.*;
import org.springframework.data.redis.connection.lettuce.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.time.Duration;
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "reservations.airport-cache", name = "redis-enabled", havingValue = "true")
@EnableConfigurationProperties(RedisProperties.class)
public class AirportRedisConfiguration {
    /** Comandos en vuelo como máximo por conexión: sobra para las 64 peticiones concurrentes permitidas. */
    static final int REQUEST_QUEUE_SIZE = 256;
    @Bean LettuceConnectionFactory airportRedisConnectionFactory(RedisProperties properties) {
        // Presupuestos de Redis únicamente; el cliente HTTP de ciudades no cambia sus timeouts.
        var options = ClientOptions.builder().socketOptions(SocketOptions.builder()
                .connectTimeout(properties.getConnectTimeout() == null ? Duration.ofMillis(250) : properties.getConnectTimeout()).build())
                // Auditoría H7: por defecto Lettuce ENCOLA sin límite los comandos mientras reconecta. Con Redis caído eso
                // acumula memoria y obliga a cada petición a esperar su timeout; rechazarlos falla al instante y la cola
                // queda acotada (el circuito y el tope por petición hacen el resto).
                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                .requestQueueSize(REQUEST_QUEUE_SIZE).build();
        var builder = LettuceClientConfiguration.builder().clientOptions(options)
                .commandTimeout(properties.getTimeout() == null ? Duration.ofMillis(250) : properties.getTimeout());
        if (properties.getSsl().isEnabled()) builder.useSsl();
        var server = new RedisStandaloneConfiguration(properties.getHost(), properties.getPort());
        server.setDatabase(properties.getDatabase());
        server.setUsername(properties.getUsername());
        server.setPassword(RedisPassword.of(properties.getPassword()));
        return new LettuceConnectionFactory(server, builder.build());
    }
    @Bean StringRedisTemplate airportRedisTemplate(LettuceConnectionFactory airportRedisConnectionFactory) {
        return new StringRedisTemplate(airportRedisConnectionFactory);
    }
}
