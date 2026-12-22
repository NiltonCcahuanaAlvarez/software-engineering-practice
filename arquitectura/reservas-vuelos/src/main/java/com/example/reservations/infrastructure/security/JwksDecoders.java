package com.example.reservations.infrastructure.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.DefaultResourceRetriever;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import java.net.MalformedURLException;
import java.net.URI;

/**
 * Decodificador JWT con un cliente de claves acotado. El constructor por defecto de Spring Security usa un
 * {@code RestTemplate} sin timeouts: con el emisor colgado y la caché de claves vacía, todas las peticiones quedan
 * bloqueadas tras una sola descarga (auditoría H3).
 *
 * <ul>
 *   <li>Descarga: conexión 500 ms, lectura 1 s, 50 KiB como máximo.</li>
 *   <li>Espera por una descarga ajena: 2 s (mayor que conexión + lectura, para que el hilo que descarga termine antes).</li>
 *   <li>Caché de claves 5 min; <b>tolerante a caídas</b>: si el refresco falla se siguen sirviendo las claves vencidas hasta 1 h.</li>
 *   <li>Refrescos limitados a uno cada 30 s, de modo que un {@code kid} desconocido no provoca una descarga por petición.</li>
 * </ul>
 */
public final class JwksDecoders {
    static final int CONNECT_TIMEOUT_MS = 500;
    static final int READ_TIMEOUT_MS = 1_000;
    static final int SIZE_LIMIT_BYTES = 51_200;
    static final long CACHE_TTL_MS = 5 * 60_000L;
    static final long REFRESH_WAIT_MS = 2_000L;
    static final long OUTAGE_TOLERANCE_MS = 60 * 60_000L;
    static final long MIN_REFRESH_INTERVAL_MS = 30_000L;

    private JwksDecoders() {}

    /**
     * Qué pasa con la descarga de claves (auditoría O-07a). Con la caída tolerada 1 h, un emisor que no responde no hace fallar ninguna
     * petición: sin esta señal nadie se entera hasta que se agota la tolerancia y nadie puede entrar.
     */
    public interface Signals {
        void unhealthy(Exception cause);
        void healthy();
        Signals NONE = new Signals() { @Override public void unhealthy(Exception cause) { } @Override public void healthy() { } };
    }

    public static NimbusJwtDecoder create(String jwkSetUri) { return create(jwkSetUri, Signals.NONE); }

    public static NimbusJwtDecoder create(String jwkSetUri, Signals signals) {
        return create(jwkSetUri, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS, CACHE_TTL_MS, REFRESH_WAIT_MS, OUTAGE_TOLERANCE_MS, MIN_REFRESH_INTERVAL_MS, signals);
    }

    static NimbusJwtDecoder create(String jwkSetUri, int connectMs, int readMs, long cacheTtlMs, long refreshWaitMs,
                                   long outageToleranceMs, long minRefreshMs) {
        return create(jwkSetUri, connectMs, readMs, cacheTtlMs, refreshWaitMs, outageToleranceMs, minRefreshMs, Signals.NONE);
    }

    static NimbusJwtDecoder create(String jwkSetUri, int connectMs, int readMs, long cacheTtlMs, long refreshWaitMs,
                                   long outageToleranceMs, long minRefreshMs, Signals signals) {
        if (refreshWaitMs <= connectMs + readMs)
            throw new IllegalArgumentException("La espera por una descarga ajena debe superar conexión + lectura");
        try {
            JWKSource<SecurityContext> source = JWKSourceBuilder
                    .<SecurityContext>create(URI.create(jwkSetUri).toURL(), new DefaultResourceRetriever(connectMs, readMs, SIZE_LIMIT_BYTES))
                    .healthReporting(report -> {
                        if (report.getHealthStatus() == com.nimbusds.jose.util.health.HealthStatus.NOT_HEALTHY) {
                            signals.unhealthy(report.getException() == null ? new IllegalStateException("sin detalle") : report.getException());
                        } else signals.healthy();
                    })
                    .cache(cacheTtlMs, refreshWaitMs)
                    .refreshAheadCache(false)
                    .outageTolerant(outageToleranceMs)
                    .rateLimited(minRefreshMs)
                    .build();
            var processor = new DefaultJWTProcessor<SecurityContext>();
            processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, source));
            // Las reclamaciones (emisor, audiencia, expiración) las valida SecurityConfiguration.claimsValidator.
            processor.setJWTClaimsSetVerifier((claims, context) -> { });
            return new NimbusJwtDecoder(processor);
        } catch (MalformedURLException ex) {
            throw new IllegalArgumentException("URL de claves inválida", ex);
        }
    }
}
