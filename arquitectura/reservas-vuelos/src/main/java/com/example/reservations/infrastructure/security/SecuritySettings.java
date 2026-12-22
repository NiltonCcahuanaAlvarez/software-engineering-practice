package com.example.reservations.infrastructure.security;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
@ConfigurationProperties("reservations.security")
public record SecuritySettings(@DefaultValue("") String issuer, @DefaultValue("") String audience,
        @DefaultValue("") String jwkSetUri, @DefaultValue("120") int requestsPerMinute,
        @DefaultValue("64") int maxConcurrent, @DefaultValue("65536") int maxBodyBytes) {
    public SecuritySettings {
        if (requestsPerMinute < 1 || requestsPerMinute > 100000 || maxConcurrent < 1 || maxConcurrent > 1024 || maxBodyBytes < 1 || maxBodyBytes > 1048576)
            throw new IllegalArgumentException("Límites HTTP inválidos");
        boolean any = !issuer.isBlank() || !audience.isBlank() || !jwkSetUri.isBlank();
        if (any && (issuer.isBlank() || audience.isBlank() || jwkSetUri.isBlank()))
            throw new IllegalArgumentException("Configurar issuer, audience y jwk-set-uri juntos");
        if (any) { secureUri(issuer); secureUri(jwkSetUri); }
    }
    private static void secureUri(String value) {
        var uri = java.net.URI.create(value);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null)
            throw new IllegalArgumentException("OIDC requiere una URL HTTPS válida");
    }
}
