package com.example.reservations.infrastructure.resilience;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import java.time.Duration;

/** Valores iniciales de docs/16-resiliencia.md. Todos se justifican allí y deben calibrarse con métricas reales. */
@ConfigurationProperties("reservations.resilience")
public record ResilienceProperties(@DefaultValue Budget budget, @DefaultValue CatalogRetry catalogRetry,
                                   @DefaultValue CatalogBreaker catalogBreaker, @DefaultValue RedisBreaker redisBreaker,
                                   @DefaultValue BrokerBreaker brokerBreaker, @DefaultValue Stale stale) {

    /** Plazo total por tipo de petición. */
    public record Budget(@DefaultValue("PT4S") Duration post, @DefaultValue("PT4.5S") Duration put,
                         @DefaultValue("PT2S") Duration delete, @DefaultValue("PT3S") Duration read) {
        public Budget {
            for (Duration d : new Duration[]{post, put, delete, read})
                if (d == null || d.compareTo(RequestBudget.MIN_STEP.multipliedBy(2)) < 0 || d.compareTo(Duration.ofMinutes(1)) > 0)
                    throw new IllegalArgumentException("Plazo de petición inválido");
        }
    }

    /** Reintentos del GET del catálogo: intentos totales, espera inicial exponencial con jitter. */
    public record CatalogRetry(@DefaultValue("3") int maxAttempts, @DefaultValue("PT0.1S") Duration initialWait,
                               @DefaultValue("2.0") double multiplier, @DefaultValue("PT0.5S") Duration maxWait,
                               @DefaultValue("0.5") double jitter) {
        public CatalogRetry {
            if (maxAttempts < 1 || maxAttempts > 5 || initialWait == null || initialWait.isNegative() || initialWait.isZero()
                    || maxWait == null || maxWait.compareTo(initialWait) < 0 || multiplier < 1 || jitter < 0 || jitter >= 1)
                throw new IllegalArgumentException("Política de reintentos inválida");
        }
    }

    /**
     * Ventana por CONTEO (las últimas 10 llamadas, mínimo 5). Con un catálogo colgado cada petición aporta un solo fallo
     * (auditoría H1) y el catálogo sólo se consulta ante un fallo de caché: una ventana temporal con mínimo de 20 llamadas
     * en 60 s no se abría salvo con ≥ 0,33 peticiones/s. Con 5 fallos seguidos se abre aunque el tráfico sea bajo.
     */
    public record CatalogBreaker(@DefaultValue("10") int windowCalls, @DefaultValue("5") int minimumCalls,
                                 @DefaultValue("50") float failureRate, @DefaultValue("PT0.5S") Duration slowCall,
                                 @DefaultValue("80") float slowRate, @DefaultValue("PT30S") Duration openWait,
                                 @DefaultValue("3") int halfOpenCalls) {
        public BreakerSettings settings() {
            return new BreakerSettings(false, windowCalls, minimumCalls, failureRate, slowCall, slowRate, openWait, halfOpenCalls);
        }
    }

    /**
     * {@code localTtl}: vigencia máxima de la copia local por instancia mientras el circuito de Redis está abierto.
     * Ventana por CONTEO (últimas 10 llamadas, mínimo 5): con la ventana temporal anterior y 20 llamadas mínimas hacía
     * falta ≈ 1 POST completo contra un Redis colgado para abrirse (auditoría H7).
     */
    public record RedisBreaker(@DefaultValue("10") int windowCalls, @DefaultValue("5") int minimumCalls,
                               @DefaultValue("50") float failureRate, @DefaultValue("PT0.05S") Duration slowCall,
                               @DefaultValue("50") float slowRate, @DefaultValue("PT15S") Duration openWait,
                               @DefaultValue("5") int halfOpenCalls, @DefaultValue("PT1M") Duration localTtl) {
        public RedisBreaker {
            if (localTtl == null || localTtl.isZero() || localTtl.isNegative() || localTtl.compareTo(Duration.ofMinutes(5)) > 0)
                throw new IllegalArgumentException("TTL de la copia local inválido");
        }
        public BreakerSettings settings() {
            return new BreakerSettings(false, windowCalls, minimumCalls, failureRate, slowCall, slowRate, openWait, halfOpenCalls);
        }
    }

    public record BrokerBreaker(@DefaultValue("10") int windowCalls, @DefaultValue("5") int minimumCalls,
                                @DefaultValue("60") float failureRate, @DefaultValue("PT2S") Duration slowCall,
                                @DefaultValue("60") float slowRate, @DefaultValue("PT30S") Duration openWait,
                                @DefaultValue("2") int halfOpenCalls) {
        public BreakerSettings settings() {
            return new BreakerSettings(false, windowCalls, minimumCalls, failureRate, slowCall, slowRate, openWait, halfOpenCalls);
        }
    }

    /** Último dato positivo conocido del catálogo, por instancia. TTL cero lo desactiva. */
    public record Stale(@DefaultValue("PT2H") Duration ttl, @DefaultValue("1000") int capacity) {
        public Stale {
            if (ttl == null || ttl.isNegative() || ttl.compareTo(Duration.ofHours(24)) > 0 || capacity < 1 || capacity > 10000)
                throw new IllegalArgumentException("Configuración de dato viejo inválida");
        }
        public boolean enabled() { return !ttl.isZero(); }
    }
}
