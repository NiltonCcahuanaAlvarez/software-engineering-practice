package com.example.reservations.infrastructure.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Seguridad del puerto de gestión (docs/19-observabilidad.md §7.1). Con {@code management.server.port} distinto del de la API,
 * Prometheus debe poder recolectar {@code /actuator/prometheus} sin un JWT que no tiene cómo conseguir. El límite deja de ser
 * el token y pasa a ser la RED: el puerto escucha sólo en {@code 127.0.0.1} salvo que el despliegue lo cambie
 * ({@code MANAGEMENT_ADDRESS}) y no debe publicarse fuera de la red interna.
 *
 * <p>Sólo salud y métricas son legibles; todo lo demás se niega. Las métricas no llevan datos personales (etiquetas acotadas,
 * docs/19 §4.4). Cuando la gestión comparte el puerto de la API esta cadena no coincide con nada y rige la de
 * {@link SecurityConfiguration}, que exige el scope {@code operations:read}.
 */
@Configuration(proxyBeanMethods = false)
public class ManagementSecurityConfiguration {
    @Bean @Order(Ordered.HIGHEST_PRECEDENCE)
    SecurityFilterChain managementSecurity(HttpSecurity http, Environment environment) throws Exception {
        // local.management.port sólo existe cuando la gestión escucha en un puerto propio.
        RequestMatcher onManagementPort = request -> {
            String port = environment.getProperty("local.management.port");
            return port != null && port.equals(Integer.toString(request.getLocalPort()));
        };
        http.securityMatcher(onManagementPort).csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable()).formLogin(form -> form.disable()).httpBasic(basic -> basic.disable())
                .logout(logout -> logout.disable())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**", "/actuator/prometheus").permitAll()
                        .anyRequest().denyAll());
        return http.build();
    }
}
