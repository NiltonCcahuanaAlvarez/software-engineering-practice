package com.example.reservations.infrastructure.resilience;
import org.junit.jupiter.api.Test;
import java.util.Set;
import static org.assertj.core.api.Assertions.*;

/** Auditoría O-15: la etiqueta de métrica es una categoría de un conjunto CERRADO, no el nombre de la clase de la excepción. */
class ErrorCategoryTest {
    @Test void commonFailuresMapToTheirCategoryThroughTheCauseChain() {
        assertThat(ErrorCategory.of(new java.net.SocketTimeoutException())).isEqualTo(ErrorCategory.TIMEOUT);
        assertThat(ErrorCategory.of(new org.springframework.dao.QueryTimeoutException("x"))).isEqualTo(ErrorCategory.TIMEOUT);
        assertThat(ErrorCategory.of(new org.springframework.jdbc.CannotGetJdbcConnectionException("pool"))).isEqualTo(ErrorCategory.POOL);
        assertThat(ErrorCategory.of(new RuntimeException("envoltorio", new java.net.ConnectException()))).isEqualTo(ErrorCategory.CONNECTION);
        assertThat(ErrorCategory.of(new org.springframework.dao.DataIntegrityViolationException("x"))).isEqualTo(ErrorCategory.DATABASE);
        assertThat(ErrorCategory.of(new IllegalStateException("bug"))).isEqualTo(ErrorCategory.DEFECT);
        assertThat(ErrorCategory.of(new java.util.NoSuchElementException())).isEqualTo(ErrorCategory.OTHER);
        assertThat(ErrorCategory.of(new com.rabbitmq.client.AlreadyClosedException(new com.rabbitmq.client.ShutdownSignalException(true, false, null, null)))).isEqualTo(ErrorCategory.BROKER);
    }
    @Test void anyThrowableYieldsOneOfAFewClosedLabels() {
        Set<String> labels = Set.of("timeout", "pool", "connection", "database", "broker", "defect", "other");
        for (Throwable t : new Throwable[]{new Error(), new OutOfMemoryError(), new RuntimeException(), new Exception(new Exception()), new UnsupportedOperationException()})
            assertThat(labels).contains(ErrorCategory.of(t).label());
    }
    @Test void aSelfReferencingCauseDoesNotLoopForever() {
        var cyclic = new RuntimeException("a"); cyclic.initCause(cyclic == null ? null : new RuntimeException("b", cyclic));
        assertThat(ErrorCategory.of(cyclic).label()).isNotBlank();
    }
}
