package com.example.reservations.infrastructure.security;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.mock.env.MockEnvironment;
import java.time.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class SecurityPolicyTest {
    @Test void requestQuotaAndBodySizeFailBeforeDispatchWithoutReflectingCredentials() throws Exception {
        var settings = new SecuritySettings("","","",2,1,20);
        var filter = new RequestSafetyFilter(settings,new SecurityProblems(new ObjectMapper()),Clock.fixed(Instant.EPOCH,ZoneOffset.UTC));
        var calls = new AtomicInteger();
        for (int i=0;i<3;i++) {
            var req = new MockHttpServletRequest("GET","/api/v1/reservas");
            req.addHeader("Authorization","Bearer SECRET");
            var res = new MockHttpServletResponse();
            filter.doFilter(req,res,(r,s)->calls.incrementAndGet());
            assertThat(res.getStatus()).isEqualTo(i < 2 ? 200 : 429);
            assertThat(res.getContentAsString()).doesNotContain("SECRET");
        }
        assertThat(calls.get()).isEqualTo(2);
        var bodyFilter = new RequestSafetyFilter(settings,new SecurityProblems(new ObjectMapper()),Clock.systemUTC());
        var req = new MockHttpServletRequest("POST","/api/v1/reservas"); req.setContent(new byte[21]);
        var res = new MockHttpServletResponse(); bodyFilter.doFilter(req,res,(r,s)->{ throw new AssertionError("body bypass"); });
        assertThat(res.getStatus()).isEqualTo(413);
    }
    @Test void validatorRequiresExpirationSubjectAndAudience() {
        var validator = SecurityConfiguration.claimsValidator("https://issuer.example", "api");
        var base = Jwt.withTokenValue("test-only").header("alg","RS256").issuer("https://issuer.example");
        assertThat(validator.validate(base.subject("one").audience(List.of("api")).build()).hasErrors()).isTrue();
        var noAudience = Jwt.withTokenValue("test-only").header("alg","RS256").issuer("https://issuer.example")
                .subject("one").expiresAt(Instant.now().plusSeconds(300)).build();
        assertThat(validator.validate(noAudience).hasErrors()).isTrue();
    }
    @Test void oidcMustBeCompleteAndUseHttpsAndUnconfiguredDecoderRejectsEverything() {
        assertThatIllegalArgumentException().isThrownBy(() -> new SecuritySettings("https://issuer.example","","",1,1,1));
        assertThatIllegalArgumentException().isThrownBy(() -> new SecuritySettings("http://issuer.example","api","https://issuer.example/keys",1,1,1));
        var decoder = new SecurityConfiguration().reservationJwtDecoder(new SecuritySettings("","","",1,1,1), new org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(io.micrometer.core.instrument.MeterRegistry.class));
        assertThatThrownBy(() -> decoder.decode("anything")).isInstanceOf(org.springframework.security.oauth2.jwt.BadJwtException.class);
    }
    @Test void productionRejectsDevelopmentSecretsAndUnencryptedConnections() {
        var security = new SecuritySettings("https://issuer.example","api","https://issuer.example/keys",1,1,1);
        var env = new MockEnvironment().withProperty("spring.datasource.url","jdbc:postgresql://db/reservations")
                .withProperty("spring.datasource.username","runtime").withProperty("spring.datasource.password","test-only")
                .withProperty("spring.flyway.user","migration");
        assertThatIllegalStateException().isThrownBy(() -> new ProductionSecurityGuard(env,security));
        env.setProperty("spring.datasource.url","jdbc:postgresql://db/reservations?sslmode=verify-full");
        env.setProperty("spring.datasource.password","reservations_dev");
        assertThatIllegalStateException().isThrownBy(() -> new ProductionSecurityGuard(env,security));
        env.setProperty("spring.datasource.password","test-only");
        declareObservabilitySettings(env);
        assertThatCode(() -> new ProductionSecurityGuard(env,security)).doesNotThrowAnyException();
        env.setProperty("reservations.airport-cache.redis-enabled","true");
        assertThatIllegalStateException().isThrownBy(() -> new ProductionSecurityGuard(env,security));
    }
    private static void declareObservabilitySettings(MockEnvironment env) {
        env.setProperty("ENVIRONMENT","prod"); env.setProperty("SERVICE_VERSION","1.2.3");
        env.setProperty("reservations.security.actor-ref-key","k".repeat(32)); env.setProperty("MANAGEMENT_ADDRESS","0.0.0.0");
    }
    /** Auditoría O-02: la URL JDBC se escribe en el log de arranque y Flyway sólo oculta password=; las credenciales no van en la cadena. */
    @Test void productionRefusesCredentialsCarriedByTheJdbcUrl() {
        var security = new SecuritySettings("https://issuer.example","api","https://issuer.example/keys",1,1,1);
        var env = new MockEnvironment().withProperty("spring.datasource.username","runtime").withProperty("spring.datasource.password","test-only")
                .withProperty("spring.flyway.user","migration");
        declareObservabilitySettings(env);
        for (String leaked : new String[]{"&sslpassword=x", "&password=x", "&user=app", "&SSLPASSWORD=x", "&passphrase=x"}) {
            env.setProperty("spring.datasource.url","jdbc:postgresql://db/reservations?sslmode=verify-full" + leaked);
            assertThatIllegalStateException().as(leaked).isThrownBy(() -> new ProductionSecurityGuard(env,security)).withMessageContaining("credenciales");
        }
        env.setProperty("spring.datasource.url","jdbc:postgresql://db/reservations?sslmode=verify-full&sslrootcert=/etc/ca.pem");
        assertThatCode(() -> new ProductionSecurityGuard(env,security)).as("los certificados por ruta sí pueden ir en la URL").doesNotThrowAnyException();
    }
    /** Auditoría O-12: ninguno de los valores por omisión de desarrollo puede llegar a producción sin que alguien lo decida. */
    @Test void productionRequiresTheObservabilityIdentityOfTheDeployment() {
        var security = new SecuritySettings("https://issuer.example","api","https://issuer.example/keys",1,1,1);
        var env = new MockEnvironment().withProperty("spring.datasource.url","jdbc:postgresql://db/reservations?sslmode=verify-full")
                .withProperty("spring.datasource.username","runtime").withProperty("spring.datasource.password","test-only").withProperty("spring.flyway.user","migration");
        assertThatIllegalStateException().as("sin ENVIRONMENT").isThrownBy(() -> new ProductionSecurityGuard(env,security)).withMessageContaining("ENVIRONMENT");
        declareObservabilitySettings(env);
        env.setProperty("ENVIRONMENT","local");
        assertThatIllegalStateException().as("ENVIRONMENT=local en producción").isThrownBy(() -> new ProductionSecurityGuard(env,security));
        env.setProperty("ENVIRONMENT","prod"); env.setProperty("SERVICE_VERSION","");
        assertThatIllegalStateException().as("sin SERVICE_VERSION").isThrownBy(() -> new ProductionSecurityGuard(env,security)).withMessageContaining("SERVICE_VERSION");
        env.setProperty("SERVICE_VERSION","1.2.3"); env.setProperty("reservations.security.actor-ref-key","corta");
        assertThatIllegalStateException().as("clave de actorRef corta").isThrownBy(() -> new ProductionSecurityGuard(env,security)).withMessageContaining("actor-ref-key");
        env.setProperty("reservations.security.actor-ref-key","k".repeat(32)); env.setProperty("MANAGEMENT_ADDRESS","");
        assertThatIllegalStateException().as("sin MANAGEMENT_ADDRESS").isThrownBy(() -> new ProductionSecurityGuard(env,security)).withMessageContaining("MANAGEMENT_ADDRESS");
        env.setProperty("MANAGEMENT_ADDRESS","10.0.0.5");
        assertThatCode(() -> new ProductionSecurityGuard(env,security)).doesNotThrowAnyException();
    }
    @Test void productionRejectsRuntimeRolesThatCanAlterAudit() {
        var jdbc = org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);
        org.mockito.Mockito.when(jdbc.queryForObject(org.mockito.ArgumentMatchers.contains("rolsuper"),org.mockito.ArgumentMatchers.eq(Boolean.class))).thenReturn(false);
        org.mockito.Mockito.when(jdbc.queryForObject(org.mockito.ArgumentMatchers.contains("has_table_privilege"),org.mockito.ArgumentMatchers.eq(Boolean.class))).thenReturn(true);
        var env = new MockEnvironment().withProperty("spring.datasource.url","jdbc:postgresql://db/reservations?sslmode=verify-full")
                .withProperty("spring.datasource.username","runtime").withProperty("spring.datasource.password","test-only").withProperty("spring.flyway.user","migration");
        declareObservabilitySettings(env);
        var guard = new ProductionSecurityGuard(env,new SecuritySettings("https://issuer.example","api","https://issuer.example/keys",1,1,1));
        assertThatIllegalStateException().isThrownBy(() -> guard.verifyRuntimeDatabasePrivileges(jdbc).afterSingletonsInstantiated());
    }
}
