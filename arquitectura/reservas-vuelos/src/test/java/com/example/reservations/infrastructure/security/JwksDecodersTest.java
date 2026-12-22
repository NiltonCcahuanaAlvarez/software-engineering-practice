package com.example.reservations.infrastructure.security;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;

/** Auditoría H3: el servidor de claves del emisor no puede bloquear a toda la API. Usa un emisor HTTP simulado local. */
class JwksDecodersTest {
    private static final RSAKey KEY;
    static {
        try { KEY = new RSAKeyGenerator(2048).keyID("k1").generate(); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
    private HttpServer server;
    private final AtomicReference<String> mode = new AtomicReference<>("ok");
    private final AtomicInteger hits = new AtomicInteger();

    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/jwks", exchange -> {
            hits.incrementAndGet();
            switch (mode.get()) {
                case "hang" -> { try { Thread.sleep(5_000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } exchange.close(); }
                case "error" -> { exchange.sendResponseHeaders(500, -1); exchange.close(); }
                default -> {
                    byte[] body = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                    exchange.close();
                }
            }
        });
        server.start();
    }
    @AfterEach void stop() { server.stop(0); }

    private String uri() { return "http://127.0.0.1:" + server.getAddress().getPort() + "/jwks"; }
    private static String token() throws Exception {
        var claims = new JWTClaimsSet.Builder().subject("user-1").issuer("https://issuer.example").audience("api")
                .expirationTime(Date.from(Instant.now().plusSeconds(300))).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k1").build(), claims);
        jwt.sign(new RSASSASigner(KEY));
        return jwt.serialize();
    }
    /** conexión 200 ms, lectura 300 ms, espera por descarga ajena 1 s, tolerancia a caídas 60 s. */
    private NimbusJwtDecoder decoder(long cacheTtlMs) { return JwksDecoders.create(uri(), 200, 300, cacheTtlMs, 1_000, 60_000, 50); }

    @Test void aHealthyIssuerVerifiesSignedTokens() throws Exception {
        assertThat(decoder(60_000).decode(token()).getSubject()).isEqualTo("user-1");
    }

    @Test void aHungIssuerWithAnEmptyKeyCacheFailsEveryConcurrentRequestQuicklyInsteadOfBlockingThemAll() throws Exception {
        mode.set("hang");
        var decoder = decoder(60_000);
        String token = token();
        var pool = Executors.newFixedThreadPool(3);
        try {
            long started = System.nanoTime();
            List<Future<Object>> results = new java.util.ArrayList<>();
            for (int i = 0; i < 3; i++) results.add(pool.submit(() -> {
                try { return (Object) decoder.decode(token); } catch (JwtException e) { return e; }
            }));
            for (var result : results) assertThat(result.get(4, TimeUnit.SECONDS)).isInstanceOf(JwtException.class);
            assertThat((System.nanoTime() - started) / 1_000_000).as("antes de la corrección quedaban bloqueadas indefinidamente").isLessThan(4_500);
        } finally { pool.shutdownNow(); }
    }

    @Test void validatedKeysKeepWorkingWhileTheIssuerIsDownEvenAfterTheCacheExpires() throws Exception {
        var decoder = decoder(200);
        String token = token();
        assertThat(decoder.decode(token).getSubject()).isEqualTo("user-1");
        Thread.sleep(400); // la caché de claves venció
        for (String failure : new String[]{"hang", "error"}) {
            mode.set(failure);
            long started = System.nanoTime();
            assertThat(decoder.decode(token).getSubject()).as("emisor: " + failure).isEqualTo("user-1");
            assertThat((System.nanoTime() - started) / 1_000_000).as("el emisor bloquea 5 s").isLessThan(4_000);
            Thread.sleep(100);
        }
    }

    @Test void itRecoversByItselfWhenTheIssuerComesBack() throws Exception {
        mode.set("error");
        var decoder = decoder(60_000);
        String token = token();
        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
        mode.set("ok");
        Thread.sleep(100); // pasa el intervalo mínimo entre refrescos
        assertThat(decoder.decode(token).getSubject()).isEqualTo("user-1");
    }

    @Test void theWaitForAnotherThreadsDownloadMustOutlastTheDownloadItself() {
        assertThatIllegalArgumentException().isThrownBy(() -> JwksDecoders.create(uri(), 500, 1_000, 60_000, 1_500, 60_000, 50));
        assertThatIllegalArgumentException().isThrownBy(() -> JwksDecoders.create("not a url", 200, 300, 60_000, 1_000, 60_000, 50));
    }
}
