package com.example.reservations.infrastructure.observability;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Auditoría O-07d: la base caída sin tráfico ahora se ve; hasta la primera sonda el valor es "sin sondear" (-1), no "caída". */
class HealthGaugesTest {
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    private final HealthGauges health = new HealthGauges(db, meters);

    private double up() { return meters.get("reservations.health.up").tag("component", "db").gauge().value(); }

    @Test void theGaugeIsUnknownUntilTheFirstProbeThenFollowsTheDatabase() {
        assertThat(up()).isEqualTo(-1.0);
        when(db.queryForObject("SELECT 1", Integer.class)).thenReturn(1);
        health.probe();
        assertThat(up()).isEqualTo(1.0);
        org.mockito.Mockito.doThrow(new CannotGetJdbcConnectionException("caída")).when(db).queryForObject("SELECT 1", Integer.class);
        health.probe();
        assertThat(up()).isEqualTo(0.0);
        org.mockito.Mockito.doReturn(1).when(db).queryForObject("SELECT 1", Integer.class);
        health.probe();
        assertThat(up()).as("se recupera sola").isEqualTo(1.0);
    }
}
