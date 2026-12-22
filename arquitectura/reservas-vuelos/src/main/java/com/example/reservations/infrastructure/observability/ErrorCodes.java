package com.example.reservations.infrastructure.observability;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;

/**
 * El código de aplicación de la respuesta de error ({@code codigo} del problema: REVISION_DESACTUALIZADA, PLAZO_AGOTADO…) deja de
 * ser sólo parte del cuerpo y pasa a la línea de acceso ({@code error.code}), a la métrica de la API ({@code error_code}) y a un
 * contador propio (auditoría O-04). El conjunto es cerrado: lo fijan el manejador de errores y {@code SecurityProblems}.
 */
public final class ErrorCodes {
    /** Atributo de la petición donde el manejador o el rechazo de seguridad dejan el código. */
    public static final String ATTRIBUTE = "reservations.error.code";
    private ErrorCodes() { }

    public static void record(HttpServletRequest request, MeterRegistry meters, String code) {
        if (request != null) request.setAttribute(ATTRIBUTE, code);
        meters.counter("reservations.errors", "codigo", code).increment();
    }
    public static String of(HttpServletRequest request) {
        return request.getAttribute(ATTRIBUTE) instanceof String code ? code : null;
    }
}
