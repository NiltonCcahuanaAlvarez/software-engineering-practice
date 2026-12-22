package com.example.reservations.infrastructure.resilience;
import org.junit.jupiter.api.Test;
import org.springframework.dao.*;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.CannotCreateTransactionException;
import java.io.EOFException;
import java.net.SocketException;
import java.sql.SQLException;
import static org.assertj.core.api.Assertions.*;

/** Auditoría H10 (residuo de H2): una conexión cortada a mitad de consulta es disponibilidad, un SQL inválido es un defecto. */
class DataAccessFailuresTest {
    private static JpaSystemException jpa(Throwable root) { return new JpaSystemException(new RuntimeException("could not execute", root)); }

    @Test void typedAvailabilityExceptionsAreAvailability() {
        for (Throwable t : new Throwable[]{new QueryTimeoutException("t"), new CannotGetJdbcConnectionException("pool", new SQLException("x")),
                new DataAccessResourceFailureException("r"), new CannotAcquireLockException("l"), new CannotCreateTransactionException("c")})
            assertThat(DataAccessFailures.isAvailability(t)).as(t.getClass().getSimpleName()).isTrue();
    }

    @Test void aConnectionCutMidQueryHiddenInsideAJpaSystemExceptionIsAvailability() {
        assertThat(DataAccessFailures.isAvailability(jpa(new SQLException("connection reset", "08006")))).isTrue();   // fallo de conexión
        assertThat(DataAccessFailures.isAvailability(jpa(new SQLException("terminating connection", "57P01")))).isTrue(); // admin_shutdown
        assertThat(DataAccessFailures.isAvailability(jpa(new SQLException("starting up", "57P03")))).isTrue();            // cannot_connect_now
        assertThat(DataAccessFailures.isAvailability(jpa(new SQLException("too many", "53300")))).isTrue();               // demasiadas conexiones
        assertThat(DataAccessFailures.isAvailability(jpa(new EOFException()))).isTrue();
        assertThat(DataAccessFailures.isAvailability(jpa(new SocketException("Connection reset")))).isTrue();
    }

    @Test void hibernateTransactionTimeoutIsAvailability() {
        // Medido en la ráfaga de 64 de H10: "transaction timeout expired" llegaba sin traducir y salía como 500.
        assertThat(DataAccessFailures.isAvailability(new org.hibernate.TransactionException("transaction timeout expired"))).isTrue();
        assertThat(DataAccessFailures.isAvailability(jpa(new org.hibernate.TransactionException("transaction timeout expired")))).isTrue();
    }

    @Test void realDefectsAreNotAvailability() {
        assertThat(DataAccessFailures.isAvailability(jpa(new SQLException("syntax error", "42601")))).isFalse();
        assertThat(DataAccessFailures.isAvailability(jpa(new SQLException("unique violation", "23505")))).isFalse();
        assertThat(DataAccessFailures.isAvailability(new BadSqlGrammarException("t", "SELECT x", new SQLException("boom")))).isFalse();
        assertThat(DataAccessFailures.isAvailability(new DataIntegrityViolationException("dup"))).isFalse();
        assertThat(DataAccessFailures.isAvailability(jpa(new IllegalStateException("bug")))).isFalse();
        assertThat(DataAccessFailures.isAvailability(jpa(new com.fasterxml.jackson.core.JsonParseException(null, "json")))).as("un JSON roto es un IOException pero no una caída").isFalse();
    }

    @Test void itSurvivesSelfReferencingAndMissingCauses() {
        var loop = new RuntimeException("loop") { @Override public synchronized Throwable getCause() { return this; } };
        assertThat(DataAccessFailures.isAvailability(loop)).isFalse();
        assertThat(DataAccessFailures.isAvailability(null)).isFalse();
        assertThat(DataAccessFailures.isAvailability(new SQLException("sin estado", (String) null))).isFalse();
    }
}
