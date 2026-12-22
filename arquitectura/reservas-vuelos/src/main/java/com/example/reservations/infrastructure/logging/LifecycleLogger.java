package com.example.reservations.infrastructure.logging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Arranque y apagado ordenado (docs/19-observabilidad.md §3.1). No nacen de una petición: llevan la correlación "startup". */
@Component
public final class LifecycleLogger {
    private static final Logger LOG = LoggerFactory.getLogger("app.lifecycle");

    @EventListener(ApplicationReadyEvent.class)
    void started() {
        try (var ignored = Correlation.open("startup")) {
            LOG.atInfo().addKeyValue("event", "app.started").log("Aplicación lista para recibir peticiones");
        }
    }

    @EventListener(ContextClosedEvent.class)
    void stopping(ContextClosedEvent event) {
        // El puerto de gestión (9090) crea un contexto hijo cuyo cierre se propaga hasta aquí: solo cuenta el principal.
        if (event.getApplicationContext().getParent() != null) {
            return;
        }
        try (var ignored = Correlation.open("shutdown")) {
            LOG.atInfo().addKeyValue("event", "app.stopping").log("Apagado ordenado iniciado");
        }
    }
}
