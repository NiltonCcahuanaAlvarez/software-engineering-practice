package com.example.reservations.application.port.out;

import java.util.UUID;

/**
 * Puerto mínimo para que el trabajo de {@code application} (despachar un mensaje, consumirlo) declare a qué correlación
 * pertenece, sin conocer el MDC, Logback ni el formato de los logs (docs/19-observabilidad.md §1.4).
 *
 * <p>Se usa con try-with-resources: todo lo que se registre dentro del bloque lleva ese {@code correlationId}, y al salir
 * se restaura el anterior (por ejemplo, el del ciclo de la tarea programada).
 */
public interface LogContext {
    Scope with(UUID correlationId);

    interface Scope extends AutoCloseable {
        @Override void close();
    }

    /** Sin contexto: para pruebas y composiciones donde no hay registro estructurado. */
    LogContext NONE = id -> () -> { };
}
