package com.example.reservations.infrastructure.adapter.out.messaging;
import com.example.reservations.application.messaging.DeliveryFailure;
import com.example.reservations.application.port.out.EventPublicationPort;
import com.example.reservations.infrastructure.resilience.BreakerSettings;
import com.example.reservations.infrastructure.resilience.FailurePolicies;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

class CircuitBreakingEventPublisherTest {
    private final AtomicInteger calls = new AtomicInteger();
    private volatile DeliveryFailure.Kind failure = DeliveryFailure.Kind.TRANSIENT;
    private volatile boolean healthy;
    private final EventPublicationPort broker = (payload, dead) -> {
        calls.incrementAndGet();
        if (!healthy) throw new DeliveryFailure(failure);
    };
    private final CircuitBreaker breaker = FailurePolicies.breaker("broker",
            new BreakerSettings(false, 10, 3, 60f, Duration.ofSeconds(2), 100f, Duration.ofMillis(150), 2), FailurePolicies::brokerFailure);
    private final CircuitBreakingEventPublisher publisher = new CircuitBreakingEventPublisher(broker, breaker);

    private DeliveryFailure.Kind kindOfFailure() {
        return catchThrowableOfType(DeliveryFailure.class, () -> publisher.publish("{}", false)).kind();
    }

    @Test void transientFailuresOpenTheCircuitAndThenTheBrokerIsNotCalledAtAll() {
        for (int i = 0; i < 3; i++) assertThat(kindOfFailure()).isEqualTo(DeliveryFailure.Kind.TRANSIENT);
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        // A partir de aquí el despachador recibe UNAVAILABLE y devuelve el mensaje sin gastar intento.
        assertThat(kindOfFailure()).isEqualTo(DeliveryFailure.Kind.UNAVAILABLE);
        assertThat(kindOfFailure()).isEqualTo(DeliveryFailure.Kind.UNAVAILABLE);
        assertThat(calls.get()).isEqualTo(3);
    }

    @Test void aBadMessageIsTheMessagesFaultAndNeverOpensTheCircuit() {
        failure = DeliveryFailure.Kind.PERMANENT;
        for (int i = 0; i < 10; i++) assertThat(kindOfFailure()).isEqualTo(DeliveryFailure.Kind.PERMANENT);
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(calls.get()).isEqualTo(10);
    }

    @Test void itRecoversByItselfOnceTheBrokerIsBack() {
        for (int i = 0; i < 3; i++) kindOfFailure();
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.HALF_OPEN));
        healthy = true;
        publisher.publish("{}", false);
        publisher.publish("{}", true);
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test void deadLettersTravelThroughTheSameProtection() {
        healthy = true;
        publisher.publish("{}", true);
        assertThat(calls.get()).isEqualTo(1);
    }
}
