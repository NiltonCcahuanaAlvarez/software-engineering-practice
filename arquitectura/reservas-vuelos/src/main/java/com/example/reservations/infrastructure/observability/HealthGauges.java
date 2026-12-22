package com.example.reservations.infrastructure.observability;

import com.example.reservations.infrastructure.logging.Correlation;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * La salud de la base como métrica ({@code reservations.health.up{component="db"}}: 1 sana, 0 caída, -1 sin sondear). Auditoría O-07d:
 * con la base caída y sin tráfico, {@code up} seguía en 1 y ningún contador se movía (sólo cuentan las peticiones fallidas), así que
 * nadie se enteraba hasta que llegara la primera petición. Se sondea cada 15 s con la misma consulta mínima que el indicador de
 * salud, fuera del scrape (un scrape no dispara una consulta) y con el tiempo acotado por {@code spring.jdbc.template.query-timeout}.
 */
@Component
public final class HealthGauges {
    private final JdbcTemplate db;
    private final AtomicInteger database = new AtomicInteger(-1);

    public HealthGauges(JdbcTemplate db, MeterRegistry meters) {
        this.db = db;
        Gauge.builder("reservations.health.up", database, AtomicInteger::get).tag("component", "db")
                .description("1 si la base responde, 0 si no, -1 si todavía no se sondeó").register(meters);
    }

    @Scheduled(initialDelay = 3000, fixedDelay = 15000)
    public void probe() {
        try (var cycle = Correlation.cycle()) {
            try { db.queryForObject("SELECT 1", Integer.class); database.set(1); }
            catch (RuntimeException unavailable) { database.set(0); }
        }
    }
}
