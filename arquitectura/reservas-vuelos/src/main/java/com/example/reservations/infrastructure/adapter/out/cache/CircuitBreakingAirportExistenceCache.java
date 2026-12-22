package com.example.reservations.infrastructure.adapter.out.cache;

import com.example.reservations.infrastructure.resilience.RequestBudget;
import com.example.reservations.infrastructure.resilience.ThrottledLog;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.Counter;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Circuito sobre el almacén distribuido. Mientras está abierto no se espera a Redis (que cuesta hasta 250 ms por
 * operación): se usa una copia local por instancia, con TTL corto, para que todas las instancias no caigan a la vez
 * sobre el catálogo. Un fallo suelto (circuito cerrado) se propaga: lo convierte en miss ResilientAirportExistenceCache.
 * No es silencioso: cada uso de la copia local cuenta en una métrica y deja un aviso (con límite de frecuencia).
 *
 * <p>Además, cada petición puede esperar a Redis como máximo {@link RequestBudget#CACHE_CAP} en total (auditoría H7):
 * superado ese tope, el resto de la petición usa la copia local como si el circuito estuviera abierto. Así un Redis
 * lento nunca se come el plazo del POST, ni siquiera antes de que el circuito acumule llamadas para abrirse.
 */
public final class CircuitBreakingAirportExistenceCache implements AirportExistenceCache {
    private static final String OPEN = "circuito abierto";
    private static final String CAP = "tope de espera por petición";
    private final AirportExistenceCache primary;
    private final AirportExistenceCache local;
    private final CircuitBreaker breaker;
    private final Counter localUses;
    private final ThrottledLog log;

    public CircuitBreakingAirportExistenceCache(AirportExistenceCache primary, AirportExistenceCache local,
                                                CircuitBreaker breaker, Counter localUses) {
        this(primary, local, breaker, localUses, null);
    }
    public CircuitBreakingAirportExistenceCache(AirportExistenceCache primary, AirportExistenceCache local,
                                                CircuitBreaker breaker, Counter localUses, ThrottledLog log) {
        this.primary = Objects.requireNonNull(primary);
        this.local = Objects.requireNonNull(local);
        this.breaker = Objects.requireNonNull(breaker);
        this.localUses = Objects.requireNonNull(localUses);
        this.log = log;
    }

    /** Toda respuesta que sale de la copia local es degradada: queda contada y avisada. */
    private void degraded(String why) {
        localUses.increment();
        if (log != null) log.log(org.slf4j.event.Level.WARN, "redis-local:" + why, "degraded.response",
                "Respuesta degradada: caché distribuida no disponible; se usa la copia local por instancia", "dependency", "redis", "reason", why);
    }

    /** Ejecuta contra Redis (protegido por el circuito) midiendo el tiempo gastado para cargarlo al tope de la petición. */
    private <T> T timed(Supplier<T> call) {
        long started = System.nanoTime();
        try {
            return breaker.executeSupplier(call);
        } finally {
            RequestBudget.chargeCache(System.nanoTime() - started);
        }
    }

    @Override public Optional<Boolean> get(String code) {
        AirportExistenceCache.validateCode(code);
        if (!RequestBudget.cacheAvailable()) { degraded(CAP); return local.get(code); }
        try {
            return timed(() -> primary.get(code));
        } catch (CallNotPermittedException open) {
            degraded(OPEN);
            return local.get(code);
        }
    }
    @Override public void put(String code, boolean exists) {
        AirportExistenceCache.validateCode(code);
        if (!RequestBudget.cacheAvailable()) { degraded(CAP); local.put(code, exists); return; }
        try {
            timed(() -> { primary.put(code, exists); return Boolean.TRUE; });
        } catch (CallNotPermittedException open) {
            degraded(OPEN);
            local.put(code, exists);
        }
    }
    @Override public void invalidate(String code) {
        AirportExistenceCache.validateCode(code);
        // La copia local se invalida siempre: no debe sobrevivir a una invalidación explícita.
        local.invalidate(code);
        if (!RequestBudget.cacheAvailable()) { degraded(CAP); return; }
        try {
            timed(() -> { primary.invalidate(code); return Boolean.TRUE; });
        } catch (CallNotPermittedException open) {
            degraded(OPEN);
        }
    }
    @Override public long size() { return primary.size(); }
    @Override public long evictions() { return primary.evictions(); }
}
