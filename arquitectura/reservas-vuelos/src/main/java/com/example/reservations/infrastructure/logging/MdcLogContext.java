package com.example.reservations.infrastructure.logging;

import com.example.reservations.application.port.out.LogContext;
import org.springframework.stereotype.Component;
import java.util.UUID;

/** Implementa el puerto {@link LogContext} de {@code application} con el MDC. */
@Component
public final class MdcLogContext implements LogContext {
    @Override public Scope with(UUID correlationId) {
        if (correlationId == null) return () -> { };
        Correlation.Scope scope = Correlation.open(correlationId.toString());
        return scope::close;
    }
}
