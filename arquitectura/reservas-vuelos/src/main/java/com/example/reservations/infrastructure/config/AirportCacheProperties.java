package com.example.reservations.infrastructure.config;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import java.time.Duration;
@ConfigurationProperties("reservations.airport-cache")
public record AirportCacheProperties(@DefaultValue("false") boolean redisEnabled,
        @DefaultValue("airports-v1") String namespace, @DefaultValue("PT5M") Duration positiveTtl,
        @DefaultValue("PT30S") Duration negativeTtl, @DefaultValue("1000") int capacity) {
    public AirportCacheProperties {
        if (namespace == null || !namespace.matches("[A-Za-z0-9_-]{1,64}") || capacity < 1 || capacity > 10000
                || positiveTtl == null || positiveTtl.toMillis() < 1 || positiveTtl.compareTo(Duration.ofHours(1)) > 0
                || negativeTtl == null || negativeTtl.toMillis() < 1 || negativeTtl.compareTo(positiveTtl) > 0)
            throw new IllegalArgumentException("Configuración de caché inválida");
    }
}
