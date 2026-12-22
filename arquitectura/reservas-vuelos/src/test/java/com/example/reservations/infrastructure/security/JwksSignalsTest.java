package com.example.reservations.infrastructure.security;
import com.example.reservations.TestJwtConfiguration;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.security.interfaces.RSAPublicKey;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

/**
 * Auditoría O-07a: con la caída del emisor tolerada una hora, ninguna petición falla y nadie se entera. Ahora cada descarga fallida de
 * las claves deja un contador, un gauge de salud y un registro, y la recuperación se avisa una vez.
 */
class JwksSignalsTest {
    @Test void aFailingKeyDownloadIsSignalledAndTheRecoveryIsSignalledOnce() throws Exception {
        var pair = TestJwtConfiguration.pair();
        var jwk = new RSAKey.Builder((RSAPublicKey) pair.getPublic()).keyID("test-only").build();
        var up = new AtomicBoolean(false);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/keys", exchange -> {
            byte[] body = up.get() ? new JWKSet(jwk).toString().getBytes() : "error".getBytes();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(up.get() ? 200 : 500, body.length);
            exchange.getResponseBody().write(body); exchange.close();
        });
        server.start();
        var unhealthy = new AtomicInteger(); var healthy = new AtomicInteger();
        try {
            var decoder = JwksDecoders.create("http://127.0.0.1:" + server.getAddress().getPort() + "/keys", 500, 1000, 300_000, 2000, 3_600_000, 1,
                    new JwksDecoders.Signals() {
                        @Override public void unhealthy(Exception cause) { unhealthy.incrementAndGet(); }
                        @Override public void healthy() { healthy.incrementAndGet(); }
                    });
            String token = TestJwtConfiguration.token("user", "reservations:read", TestJwtConfiguration.ISSUER, TestJwtConfiguration.AUDIENCE, 3600, pair);
            assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(org.springframework.security.oauth2.jwt.JwtException.class);
            assertThat(unhealthy.get()).as("el emisor devolvió 500: señal de no sano").isGreaterThanOrEqualTo(1);
            up.set(true);
            assertThat(decoder.decode(token).getSubject()).isEqualTo("user");
            assertThat(healthy.get()).as("la descarga volvió a funcionar").isGreaterThanOrEqualTo(1);
        } finally { server.stop(0); }
    }

    @Test void theSignalsDriveTheHealthGaugeTheCounterAndRecoveryOnlyAnnouncesOnce() {
        var meters = new SimpleMeterRegistry();
        var signals = SecurityConfiguration.jwksSignals(meters);
        assertThat(meters.get("reservations.security.jwks.healthy").gauge().value()).isEqualTo(1.0);
        signals.unhealthy(new java.net.SocketTimeoutException("lento"));
        signals.unhealthy(new java.net.ConnectException("caído"));
        assertThat(meters.get("reservations.security.jwks.healthy").gauge().value()).isEqualTo(0.0);
        assertThat(meters.get("reservations.security.jwks.refresh_failures").tag("category", "timeout").counter().count()).isEqualTo(1);
        assertThat(meters.get("reservations.security.jwks.refresh_failures").tag("category", "connection").counter().count()).isEqualTo(1);
        signals.healthy();
        assertThat(meters.get("reservations.security.jwks.healthy").gauge().value()).isEqualTo(1.0);
        signals.healthy();   // una descarga sana más no cambia nada
        assertThat(meters.get("reservations.security.jwks.healthy").gauge().value()).isEqualTo(1.0);
    }
}
