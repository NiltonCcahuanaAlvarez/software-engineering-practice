package com.example.reservations.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import java.net.URI;
import java.time.Duration;

@ConfigurationProperties("reservations.airport-provider")
public record AirportProviderProperties(URI baseUrl, @DefaultValue("/cities") String citiesPath,
        @DefaultValue("X-API-Key") String authHeader, String authValue,
        @DefaultValue("8") int maxConcurrent, @DefaultValue("PT5M") Duration cacheTtl,
        @DefaultValue("10000") int cacheCapacity,
        // Timeouts por proveedor (etapa 16): lo que tolera este catálogo no es lo que tolerará el próximo servicio.
        @DefaultValue("PT0.5S") Duration connectTimeout, @DefaultValue("PT2S") Duration readTimeout) {
    public AirportProviderProperties {
        if (baseUrl == null || !("https".equals(baseUrl.getScheme()) || "http".equals(baseUrl.getScheme()))
                || baseUrl.getHost() == null || baseUrl.getRawUserInfo() != null || baseUrl.getQuery() != null || baseUrl.getFragment() != null)
            throw new IllegalArgumentException("URL base del proveedor inválida");
        if (citiesPath == null || !citiesPath.matches("/[A-Za-z0-9/_-]+")) throw new IllegalArgumentException("Ruta de ciudades inválida");
        if (authHeader == null || !authHeader.matches("[A-Za-z][A-Za-z0-9-]*")
                || java.util.Set.of("host", "content-length", "connection", "transfer-encoding", "accept").contains(authHeader.toLowerCase(java.util.Locale.ROOT)))
            throw new IllegalArgumentException("Nombre de cabecera de autenticación inválido");
        if (authValue == null || authValue.isBlank() || authValue.contains("\r") || authValue.contains("\n"))
            throw new IllegalArgumentException("Se requiere credencial del proveedor");
        if (maxConcurrent < 1 || cacheCapacity < 1 || cacheTtl == null || cacheTtl.isZero() || cacheTtl.isNegative())
            throw new IllegalArgumentException("Límites del proveedor inválidos");
        if (connectTimeout == null || connectTimeout.isZero() || connectTimeout.isNegative() || connectTimeout.compareTo(Duration.ofSeconds(10)) > 0
                || readTimeout == null || readTimeout.isZero() || readTimeout.isNegative() || readTimeout.compareTo(Duration.ofSeconds(30)) > 0)
            throw new IllegalArgumentException("Timeouts del proveedor inválidos");
    }
    @Override public String toString() { return "AirportProviderProperties[credentials=REDACTED]"; }
}
