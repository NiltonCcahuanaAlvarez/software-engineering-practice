package com.example.reservations.infrastructure.observability;

/**
 * La operación de negocio de una petición (create, find, list, modify, cancel), derivada del método y de la ruta. Es la etiqueta
 * {@code operation} de {@code http.server.requests} y un campo de la línea de acceso: permite preguntar "latencia y tasa de error del alta"
 * sin conocer las rutas. Conjunto CERRADO de 6 valores; todo lo demás (rutas inexistentes, actuator, documentación) es {@code other}.
 */
public final class Operations {
    private Operations() { }

    /** @param route la plantilla de la ruta ({@code /api/v1/reservas} o {@code /api/v1/reservas/{...}}), nunca la ruta con el id */
    public static String of(String method, String route) {
        if (method == null || route == null) return "other";
        boolean collection = route.equals("/api/v1/reservas");
        boolean item = route.startsWith("/api/v1/reservas/") && route.indexOf('{') > 0 && route.indexOf('/', "/api/v1/reservas/".length()) < 0;
        return switch (method) {
            case "POST" -> collection ? "create" : "other";
            case "GET", "HEAD" -> collection ? "list" : item ? "find" : "other";
            case "PUT" -> item ? "modify" : "other";
            case "DELETE" -> item ? "cancel" : "other";
            default -> "other";
        };
    }
}
