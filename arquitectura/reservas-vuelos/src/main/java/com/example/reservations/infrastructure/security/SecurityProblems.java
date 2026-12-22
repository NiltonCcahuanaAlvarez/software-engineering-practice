package com.example.reservations.infrastructure.security;
import com.example.reservations.infrastructure.logging.Correlation;
import com.example.reservations.infrastructure.resilience.ThrottledLog;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.http.*;
import org.slf4j.MDC;
import org.slf4j.event.Level;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;

/**
 * Respuesta de rechazo de seguridad (401/403/408/413/429/503) y su rastro: una métrica por estado y un registro
 * {@code security.rejected} con la razón y la referencia del actor (nunca el token ni la IP), limitado a uno por minuto por
 * actor y estado para que un cliente que insiste no inunde el registro (docs/19-observabilidad.md §3).
 */
public final class SecurityProblems {
    private final ObjectMapper json;
    private final MeterRegistry meters;
    private final ThrottledLog rejections = new ThrottledLog(org.slf4j.LoggerFactory.getLogger("security.audit"), Duration.ofMinutes(1));
    public SecurityProblems(ObjectMapper json) { this(json, new SimpleMeterRegistry()); }
    public SecurityProblems(ObjectMapper json, MeterRegistry meters) { this.json = json; this.meters = meters; }

    private static String defaultReason(int status) {
        return switch (status) { case 401 -> "invalid_or_missing_token"; case 403 -> "forbidden"; case 408 -> "body_too_slow";
            case 413 -> "body_too_large"; case 429 -> "rate_limit"; case 503 -> "idp_unavailable"; default -> "invalid_request"; };
    }
    public void write(HttpServletRequest request, HttpServletResponse response, int status) throws IOException {
        write(request, response, status, defaultReason(status));
    }
    public void write(HttpServletRequest request, HttpServletResponse response, int status, String reason) throws IOException {
        Object correlation = request.getAttribute("security.requestId");
        if (correlation == null) correlation = java.util.UUID.randomUUID().toString();
        response.setHeader("X-Request-ID", correlation.toString());
        meters.counter("reservations.security.rejected", "status", String.valueOf(status)).increment();
        Object attribute = request.getAttribute("security.actorRef");
        String actor = attribute instanceof String ref ? ref : MDC.get(Correlation.ACTOR) != null ? MDC.get(Correlation.ACTOR) : "unknown";
        // El 503 del emisor de identidad deja a todos sin poder entrar: es un aviso (WARN), el resto es información.
        // actorRef y correlationId van por el MDC, nunca como par clave-valor (un nombre repetido pierde el registro entero).
        try (var ignored = Correlation.openIfAbsent(correlation.toString()); var actorScope = Correlation.actor(actor)) {
            rejections.log(status == 503 ? Level.WARN : Level.INFO, status + ":" + actor, "security.rejected", "Petición rechazada",
                    "status", status, "reason", reason);
        }
        String code = switch (status) { case 401 -> "AUTENTICACION_REQUERIDA"; case 403 -> "OPERACION_NO_PERMITIDA";
            case 408 -> "SOLICITUD_DEMASIADO_LENTA"; case 413 -> "SOLICITUD_DEMASIADO_GRANDE"; case 429 -> "LIMITE_EXCEDIDO"; case 503 -> "SERVICIO_NO_DISPONIBLE"; default -> "SOLICITUD_INVALIDA"; };
        com.example.reservations.infrastructure.observability.ErrorCodes.record(request, meters, code);
        response.setStatus(status); response.setContentType("application/problem+json"); response.setHeader("Cache-Control", "no-store");
        if (status == 401) response.setHeader("WWW-Authenticate", "Bearer");
        if (status == 408) response.setHeader("Connection", "close");
        if (status == 429) response.setHeader("Retry-After", "60");
        if (status == 503) response.setHeader("Retry-After", "5");
        json.writeValue(response.getOutputStream(), Map.of("type", "urn:reservations:problem:" + code.toLowerCase(java.util.Locale.ROOT).replace('_','-'),
                "title", org.springframework.http.HttpStatus.valueOf(status).getReasonPhrase(), "status", status,
                "detail", "La solicitud no puede ser atendida.", "instance", request.getRequestURI(), "codigo", code));
    }
}
