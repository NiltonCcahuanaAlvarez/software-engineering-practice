package com.example.reservations.infrastructure.resilience;
import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.application.messaging.DeliveryFailure;
import org.junit.jupiter.api.Test;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.*;
import static org.assertj.core.api.Assertions.*;

/** Verifica la tabla de clasificación de docs/16-resiliencia.md §4. */
class FailurePoliciesTest {
    private static ExternalCatalogException catalog(ExternalCatalogException.Kind kind, Integer status) { return new ExternalCatalogException(kind, status); }

    @Test void catalogFailuresCountOnlyWhenTheCatalogIsUnhealthy() {
        assertThat(FailurePolicies.catalogFailure(catalog(TRANSPORT, null))).isTrue();
        assertThat(FailurePolicies.catalogFailure(catalog(SERVER_ERROR, 500))).isTrue();
        assertThat(FailurePolicies.catalogFailure(catalog(SERVER_ERROR, 503))).isTrue();
        assertThat(FailurePolicies.catalogFailure(catalog(INVALID_RESPONSE, 200))).isTrue();
        assertThat(FailurePolicies.catalogFailure(catalog(CLIENT_ERROR, 429))).isTrue();
        // 404 y demás 4xx: culpa de nuestra petición o credencial; abrir el circuito no lo arregla.
        for (int status : new int[]{400, 401, 403, 404, 405}) assertThat(FailurePolicies.catalogFailure(catalog(CLIENT_ERROR, status))).isFalse();
        // Nuestro propio límite, el circuito y el plazo no son salud del catálogo.
        for (var kind : new ExternalCatalogException.Kind[]{SATURATED, CIRCUIT_OPEN, DEADLINE})
            assertThat(FailurePolicies.catalogFailure(catalog(kind, null))).isFalse();
        assertThat(FailurePolicies.catalogFailure(new IllegalArgumentException("código"))).isFalse();
    }

    @Test void onlyTransientCatalogFailuresAreRetried() {
        assertThat(FailurePolicies.catalogRetryable(catalog(TRANSPORT, null))).isTrue();
        for (int status : new int[]{502, 503, 504}) assertThat(FailurePolicies.catalogRetryable(catalog(SERVER_ERROR, status))).isTrue();
        // 500 suele ser determinista; 429 pide aire; el resto no cambia al repetir.
        assertThat(FailurePolicies.catalogRetryable(catalog(SERVER_ERROR, 500))).isFalse();
        assertThat(FailurePolicies.catalogRetryable(catalog(SERVER_ERROR, null))).isFalse();
        assertThat(FailurePolicies.catalogRetryable(catalog(CLIENT_ERROR, 429))).isFalse();
        assertThat(FailurePolicies.catalogRetryable(catalog(CLIENT_ERROR, 404))).isFalse();
        assertThat(FailurePolicies.catalogRetryable(catalog(INVALID_RESPONSE, 200))).isFalse();
        for (var kind : new ExternalCatalogException.Kind[]{SATURATED, CIRCUIT_OPEN, DEADLINE})
            assertThat(FailurePolicies.catalogRetryable(catalog(kind, null))).isFalse();
        assertThat(FailurePolicies.catalogRetryable(new RuntimeException())).isFalse();
    }

    @Test void redisFailuresExcludeOurOwnInvalidInput() {
        assertThat(FailurePolicies.redisFailure(new IllegalStateException("timeout"))).isTrue();
        assertThat(FailurePolicies.redisFailure(new IllegalArgumentException("código"))).isFalse();
    }

    @Test void brokerFailuresExcludeBadMessagesAndAnOpenCircuit() {
        assertThat(FailurePolicies.brokerFailure(new DeliveryFailure(DeliveryFailure.Kind.TRANSIENT))).isTrue();
        assertThat(FailurePolicies.brokerFailure(new DeliveryFailure(DeliveryFailure.Kind.UNKNOWN))).isTrue();
        assertThat(FailurePolicies.brokerFailure(new DeliveryFailure(DeliveryFailure.Kind.PERMANENT))).isFalse();
        assertThat(FailurePolicies.brokerFailure(new DeliveryFailure(DeliveryFailure.Kind.UNAVAILABLE))).isFalse();
        assertThat(FailurePolicies.brokerFailure(new IllegalStateException("x"))).isTrue();
    }

    @Test void breakerSettingsRejectNonsense() {
        var ok = java.time.Duration.ofSeconds(1);
        assertThatIllegalArgumentException().isThrownBy(() -> new BreakerSettings(true, 0, 1, 50, ok, 50, ok, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new BreakerSettings(true, 1, 1, 0, ok, 50, ok, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new BreakerSettings(true, 1, 1, 50, ok, 101, ok, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new BreakerSettings(true, 1, 1, 50, java.time.Duration.ZERO, 50, ok, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new BreakerSettings(true, 1, 1, 50, ok, 50, ok, 0));
    }

    /** Etapa 18, tarea 2: una sola tabla decide a la vez qué cuenta para el circuito y qué se reintenta. */
    @Test void aSingleClassificationDrivesBothTheCircuitAndTheRetry() {
        record Row(ExternalCatalogException.Kind kind, Integer status, FailureClass expected) {}
        var table = java.util.List.of(
                new Row(TRANSPORT, null, FailureClass.TRANSIENT),
                new Row(SERVER_ERROR, 502, FailureClass.TRANSIENT), new Row(SERVER_ERROR, 503, FailureClass.TRANSIENT), new Row(SERVER_ERROR, 504, FailureClass.TRANSIENT),
                new Row(SERVER_ERROR, 500, FailureClass.UNHEALTHY), new Row(SERVER_ERROR, null, FailureClass.UNHEALTHY),
                new Row(INVALID_RESPONSE, 200, FailureClass.UNHEALTHY), new Row(CLIENT_ERROR, 429, FailureClass.UNHEALTHY),
                new Row(CLIENT_ERROR, 400, FailureClass.PERMANENT), new Row(CLIENT_ERROR, 401, FailureClass.PERMANENT),
                new Row(CLIENT_ERROR, 403, FailureClass.PERMANENT), new Row(CLIENT_ERROR, 404, FailureClass.PERMANENT),
                new Row(SATURATED, null, FailureClass.LOCAL), new Row(CIRCUIT_OPEN, null, FailureClass.LOCAL), new Row(DEADLINE, null, FailureClass.LOCAL));
        for (Row row : table) {
            var failure = new ExternalCatalogException(row.kind(), row.status());
            assertThat(FailurePolicies.classifyCatalog(failure)).as(row.kind() + " " + row.status()).isEqualTo(row.expected());
            assertThat(FailurePolicies.catalogFailure(failure)).isEqualTo(row.expected().countsForCircuit());
            assertThat(FailurePolicies.catalogRetryable(failure)).isEqualTo(row.expected().retryable());
        }
        // Invariante: lo que se reintenta también cuenta para el circuito (si no, el reintento taparía una dependencia enferma).
        for (FailureClass c : FailureClass.values()) if (c.retryable()) assertThat(c.countsForCircuit()).as(c.name()).isTrue();
        assertThat(FailurePolicies.classifyCatalog(new IllegalArgumentException("código"))).isEqualTo(FailureClass.PERMANENT);
    }

    @Test void redisAndBrokerUseTheSameClassesWithoutInProcessRetries() {
        assertThat(FailurePolicies.classifyRedis(new IllegalStateException("timeout"))).isEqualTo(FailureClass.TRANSIENT);
        assertThat(FailurePolicies.classifyRedis(new IllegalArgumentException("código"))).isEqualTo(FailureClass.PERMANENT);
        assertThat(FailurePolicies.classifyBroker(new DeliveryFailure(DeliveryFailure.Kind.TRANSIENT))).isEqualTo(FailureClass.TRANSIENT);
        assertThat(FailurePolicies.classifyBroker(new DeliveryFailure(DeliveryFailure.Kind.UNKNOWN))).isEqualTo(FailureClass.TRANSIENT);
        assertThat(FailurePolicies.classifyBroker(new DeliveryFailure(DeliveryFailure.Kind.PERMANENT))).isEqualTo(FailureClass.PERMANENT);
        assertThat(FailurePolicies.classifyBroker(new DeliveryFailure(DeliveryFailure.Kind.UNAVAILABLE))).isEqualTo(FailureClass.LOCAL);
    }
}
