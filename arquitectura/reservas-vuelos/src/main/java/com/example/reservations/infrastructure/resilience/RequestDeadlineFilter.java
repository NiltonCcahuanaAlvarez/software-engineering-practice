package com.example.reservations.infrastructure.resilience;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.time.Duration;

/**
 * Abre el presupuesto de tiempo antes de la seguridad, de modo que cuente también la validación del token.
 * Se registra en ResilienceConfiguration (no es un @Component) para no cargarse en slices de prueba sin sus propiedades.
 */
public final class RequestDeadlineFilter extends OncePerRequestFilter {
    private final ResilienceProperties.Budget budget;

    public RequestDeadlineFilter(ResilienceProperties properties) { this.budget = properties.budget(); }

    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    Duration totalFor(String method) {
        return switch (method) {
            case "POST" -> budget.post();
            case "PUT" -> budget.put();
            case "DELETE" -> budget.delete();
            default -> budget.read();
        };
    }

    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try (var ignored = RequestBudget.open(totalFor(request.getMethod()), response)) {
            chain.doFilter(request, response);
        }
    }
}
