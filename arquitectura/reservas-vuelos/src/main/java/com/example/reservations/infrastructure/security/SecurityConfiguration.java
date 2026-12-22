package com.example.reservations.infrastructure.security;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.config.annotation.ObjectPostProcessor;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SecuritySettings.class)
public class SecurityConfiguration {
    public static OAuth2TokenValidator<Jwt> claimsValidator(String issuer, String audience) {
        return new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer), jwt -> {
            boolean valid = jwt.getExpiresAt() != null && jwt.getSubject() != null && !jwt.getSubject().isBlank()
                    && jwt.getSubject().length() <= 255 && jwt.getAudience() != null && jwt.getAudience().contains(audience);
            return valid ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Token no válido", null));
        });
    }
    @Bean @ConditionalOnMissingBean(JwtDecoder.class)
    JwtDecoder reservationJwtDecoder(SecuritySettings settings, org.springframework.beans.factory.ObjectProvider<io.micrometer.core.instrument.MeterRegistry> registries) {
        if (settings.issuer().isBlank()) return token -> { throw new BadJwtException("Identidad no configurada"); };
        NimbusJwtDecoder decoder = JwksDecoders.create(settings.jwkSetUri(), jwksSignals(registries.getIfAvailable(io.micrometer.core.instrument.simple.SimpleMeterRegistry::new)));
        decoder.setJwtValidator(claimsValidator(settings.issuer(), settings.audience()));
        return decoder;
    }
    /** Gauge de salud, contador y registro (con límite) de cada descarga de claves fallida, y aviso de recuperación (auditoría O-07a). */
    static JwksDecoders.Signals jwksSignals(io.micrometer.core.instrument.MeterRegistry meters) {
        var healthy = new java.util.concurrent.atomic.AtomicInteger(1);
        io.micrometer.core.instrument.Gauge.builder("reservations.security.jwks.healthy", healthy, java.util.concurrent.atomic.AtomicInteger::get)
                .description("1 si la última descarga de claves del emisor funcionó, 0 si falló").register(meters);
        var log = new com.example.reservations.infrastructure.resilience.ThrottledLog(org.slf4j.LoggerFactory.getLogger("security.identity-provider"), java.time.Duration.ofMinutes(1));
        return new JwksDecoders.Signals() {
            @Override public void unhealthy(Exception cause) {
                healthy.set(0);
                var category = com.example.reservations.infrastructure.resilience.ErrorCategory.of(cause);
                meters.counter("reservations.security.jwks.refresh_failures", "category", category.label()).increment();
                log.log(org.slf4j.event.Level.WARN, "jwks:" + category, "dependency.call", "No se pudieron descargar las claves del emisor; se siguen sirviendo las de la caché mientras dure la tolerancia",
                        "dependency", "jwks", "outcome", "refresh_failed", "category", category.label(), "errorClass", cause.getClass().getSimpleName());
            }
            @Override public void healthy() {
                if (healthy.getAndSet(1) == 0) org.slf4j.LoggerFactory.getLogger("security.identity-provider").atInfo()
                        .addKeyValue("event", "dependency.call").addKeyValue("dependency", "jwks").addKeyValue("outcome", "recovered").log("Las claves del emisor se descargan de nuevo");
            }
        };
    }
    @Bean SecurityFilterChain reservationSecurity(HttpSecurity http, SecuritySettings settings, ObjectMapper json, Environment environment,
            org.springframework.beans.factory.ObjectProvider<io.micrometer.core.instrument.MeterRegistry> registries) throws Exception {
        var meters = registries.getIfAvailable(io.micrometer.core.instrument.simple.SimpleMeterRegistry::new);
        var problems = new SecurityProblems(json, meters);
        // HMAC de la referencia del actor en los logs (docs/19 §3.3). Sin clave se genera una por proceso (segura, pero no estable).
        var actors = ActorRefs.withKey(environment.getProperty("reservations.security.actor-ref-key", ""));
        if (!actors.stable()) try (var startup = com.example.reservations.infrastructure.logging.Correlation.open("startup")) {
            org.slf4j.LoggerFactory.getLogger("security.config").atInfo().addKeyValue("event", "app.started")
                    .log("reservations.security.actor-ref-key no está configurada: actorRef cambia entre reinicios e instancias");
        }
        boolean localDocumentation = environment.acceptsProfiles(Profiles.of("local & !prod"));
        String[] documentationPaths = {"/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html"};
        http.csrf(csrf -> csrf.disable()).sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable()).formLogin(form -> form.disable()).httpBasic(basic -> basic.disable())
                .logout(logout -> logout.disable())
                .authorizeHttpRequests(auth -> {
                    if (localDocumentation) {
                        auth.requestMatchers(HttpMethod.GET, documentationPaths).permitAll()
                                .requestMatchers(HttpMethod.HEAD, documentationPaths).permitAll();
                    }
                    auth
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html", "/actuator/**").hasAuthority("SCOPE_operations:read")
                        .requestMatchers(HttpMethod.GET, "/api/v1/reservas", "/api/v1/reservas/**").hasAuthority("SCOPE_reservations:read")
                        .requestMatchers(HttpMethod.HEAD, "/api/v1/reservas", "/api/v1/reservas/**").hasAuthority("SCOPE_reservations:read")
                        .requestMatchers(HttpMethod.POST, "/api/v1/reservas").hasAuthority("SCOPE_reservations:write")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/reservas/*").hasAuthority("SCOPE_reservations:write")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/reservas/*").hasAuthority("SCOPE_reservations:write")
                        .anyRequest().denyAll();
                })
                .exceptionHandling(ex -> ex.authenticationEntryPoint((req,res,error) -> problems.write(req,res,401))
                        .accessDeniedHandler((req,res,error) -> problems.write(req,res,403)))
                .oauth2ResourceServer(oauth -> {
                    oauth.jwt(jwt -> {}).authenticationEntryPoint((req,res,error) -> problems.write(req,res,401))
                            .accessDeniedHandler((req,res,error) -> problems.write(req,res,403));
                    // Por defecto el filtro de bearer RELANZA AuthenticationServiceException (emisor no disponible) y el
                    // contenedor responde un 500 genérico. Un fallo de infraestructura al verificar el token no es un token
                    // inválido: se responde 503 con Retry-After; 401 haría que los clientes descarten sesiones válidas.
                    oauth.addObjectPostProcessor(new ObjectPostProcessor<BearerTokenAuthenticationFilter>() {
                        @Override public <O extends BearerTokenAuthenticationFilter> O postProcess(O filter) {
                            filter.setAuthenticationFailureHandler((req,res,error) -> {
                                if (error instanceof AuthenticationServiceException) {
                                    org.slf4j.LoggerFactory.getLogger("security.identity-provider").atWarn()
                                            .addKeyValue("event", "dependency.call").addKeyValue("dependency", "jwks")
                                            .addKeyValue("outcome", "unavailable").addKeyValue("errorClass", rootType(error))
                                            .log("No se pudo verificar la identidad por un fallo de infraestructura");
                                    problems.write(req,res,503,"idp_unavailable");
                                } else problems.write(req,res,401);
                            });
                            return filter;
                        }
                    });
                })
                .addFilterBefore(new RequestSafetyFilter(new SecuritySettings(settings.issuer(), settings.audience(), settings.jwkSetUri(),
                        Math.min(100000, settings.requestsPerMinute() * 5), settings.maxConcurrent(), settings.maxBodyBytes()), problems, Clock.systemUTC(), true, actors, meters),
                        BearerTokenAuthenticationFilter.class)
                .addFilterAfter(new RequestSafetyFilter(settings, problems, Clock.systemUTC(), false, actors, meters), BearerTokenAuthenticationFilter.class);
        return http.build();
    }
    private static String rootType(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        return root.getClass().getSimpleName(); // sólo el tipo: el mensaje podría incluir la URL del emisor
    }
}
