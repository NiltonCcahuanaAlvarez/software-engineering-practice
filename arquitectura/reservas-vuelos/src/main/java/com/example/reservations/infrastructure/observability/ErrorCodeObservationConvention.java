package com.example.reservations.infrastructure.observability;

import io.micrometer.common.KeyValue;
import io.micrometer.common.KeyValues;
import org.springframework.http.server.observation.DefaultServerRequestObservationConvention;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.stereotype.Component;

/**
 * Añade a {@code http.server.requests} la etiqueta {@code operation} (create, find, list, modify, cancel, other) y la etiqueta {@code error_code} (el {@code codigo} del problema, o {@code none}). Medido en la
 * auditoría O-04: con las excepciones resueltas por el manejador, la etiqueta {@code exception} es {@code none} en todos los casos y
 * un pico de 409 no se podía descomponer en versión, idempotencia o permisos. El conjunto de valores es cerrado (≈ 16 códigos).
 */
@Component
public final class ErrorCodeObservationConvention extends DefaultServerRequestObservationConvention {
    @Override public KeyValues getLowCardinalityKeyValues(ServerRequestObservationContext context) {
        String code = ErrorCodes.of(context.getCarrier());
        Object pattern = context.getCarrier().getAttribute(org.springframework.web.servlet.HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String operation = Operations.of(context.getCarrier().getMethod(), pattern instanceof String route ? route : null);
        return super.getLowCardinalityKeyValues(context).and(KeyValue.of("error_code", code == null ? "none" : code), KeyValue.of("operation", operation));
    }
}
