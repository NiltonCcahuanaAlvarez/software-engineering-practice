package com.example.reservations;
import com.example.reservations.infrastructure.security.SecurityConfiguration;
import com.nimbusds.jose.jwk.*;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.security.oauth2.jwt.*;
import java.security.*;
import java.security.interfaces.*;
import java.time.Instant;
import java.util.List;

/** Claves efímeras exclusivamente en tests. Nunca se empaqueta en el jar productivo. */
@TestConfiguration(proxyBeanMethods = false)
public class TestJwtConfiguration {
    public static final String ISSUER = "https://identity.example.test";
    public static final String AUDIENCE = "reservations-test";
    private static final KeyPair PAIR = pair();
    public static KeyPair pair() {
        try { var generator = KeyPairGenerator.getInstance("RSA"); generator.initialize(2048); return generator.generateKeyPair(); }
        catch (GeneralSecurityException ex) { throw new IllegalStateException(ex); }
    }
    @Bean @Primary public JwtDecoder testJwtDecoder() {
        var decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) PAIR.getPublic()).build();
        decoder.setJwtValidator(SecurityConfiguration.claimsValidator(ISSUER, AUDIENCE));
        return decoder;
    }
    public static String token(String subject) { return token(subject, "reservations:read reservations:write operations:read", ISSUER, AUDIENCE, 3600, PAIR); }
    public static String tokenWith(String subject, String scopes, String issuer, String audience, long seconds) {
        return token(subject, scopes, issuer, audience, seconds, PAIR);
    }
    public static String token(String subject, String scopes, String issuer, String audience, long seconds, KeyPair key) {
        var rsa = new com.nimbusds.jose.jwk.RSAKey.Builder((RSAPublicKey) key.getPublic()).privateKey((RSAPrivateKey) key.getPrivate()).keyID("test-only").build();
        var encoder = new NimbusJwtEncoder((selector, context) -> selector.select(new JWKSet(rsa)));
        var claims = JwtClaimsSet.builder().issuer(issuer).subject(subject).audience(List.of(audience))
                .issuedAt(Instant.now().minusSeconds(600)).expiresAt(Instant.now().plusSeconds(seconds)).claim("scope", scopes).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(org.springframework.security.oauth2.jose.jws.SignatureAlgorithm.RS256).build(), claims)).getTokenValue();
    }
}
