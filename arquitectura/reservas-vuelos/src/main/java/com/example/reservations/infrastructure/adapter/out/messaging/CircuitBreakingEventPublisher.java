package com.example.reservations.infrastructure.adapter.out.messaging;

import com.example.reservations.application.messaging.DeliveryFailure;
import com.example.reservations.application.port.out.EventPublicationPort;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import java.util.Objects;

/**
 * Circuito sobre la publicación al broker. Con el circuito abierto informa UNAVAILABLE: el despachador devuelve el
 * mensaje al outbox sin gastar un intento y corta el lote. Así una caída larga del broker no deja eventos como "muertos".
 * No hay reintento en proceso: el reintento es el outbox durable.
 */
public final class CircuitBreakingEventPublisher implements EventPublicationPort {
    private final EventPublicationPort delegate;
    private final CircuitBreaker breaker;
    public CircuitBreakingEventPublisher(EventPublicationPort delegate, CircuitBreaker breaker) {
        this.delegate = Objects.requireNonNull(delegate);
        this.breaker = Objects.requireNonNull(breaker);
    }
    @Override public void publish(String payload, boolean deadLetter) {
        try {
            breaker.executeRunnable(() -> delegate.publish(payload, deadLetter));
        } catch (CallNotPermittedException open) {
            throw new DeliveryFailure(DeliveryFailure.Kind.UNAVAILABLE);
        }
    }
}
