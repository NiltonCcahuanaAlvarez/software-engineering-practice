package com.example.reservations.infrastructure.adapter.out.cache;

import io.micrometer.core.instrument.*;
import java.util.Optional;

/** Errores de Redis son misses, nunca una respuesta de negocio ni una excepción pública. */
public final class ResilientAirportExistenceCache implements AirportExistenceCache {
    private final AirportExistenceCache delegate;
    private final Counter hits, misses, errors, invalidations;
    public ResilientAirportExistenceCache(AirportExistenceCache delegate, MeterRegistry registry, String backend) {
        this.delegate = delegate;
        Tags tags = Tags.of("cache", "airport_existence", "backend", backend);
        hits = registry.counter("reservations.cache.hits", tags);
        misses = registry.counter("reservations.cache.misses", tags);
        errors = registry.counter("reservations.cache.errors", tags);
        invalidations = registry.counter("reservations.cache.invalidations", tags);
        Gauge.builder("reservations.cache.size", delegate, AirportExistenceCache::size).tags(tags).register(registry);
        FunctionCounter.builder("reservations.cache.evictions", delegate, AirportExistenceCache::evictions).tags(tags).register(registry);
    }
    @Override public Optional<Boolean> get(String code) {
        AirportExistenceCache.validateCode(code);
        Optional<Boolean> value;
        try { value = delegate.get(code); }
        catch (RuntimeException ex) { errors.increment(); value = Optional.empty(); }
        if (value.isPresent()) hits.increment(); else misses.increment();
        return value;
    }
    @Override public void put(String code, boolean exists) {
        AirportExistenceCache.validateCode(code);
        try { delegate.put(code, exists); } catch (RuntimeException ex) { errors.increment(); }
    }
    @Override public void invalidate(String code) {
        AirportExistenceCache.validateCode(code);
        try { delegate.invalidate(code); invalidations.increment(); } catch (RuntimeException ex) { errors.increment(); }
    }
    @Override public long size() { return delegate.size(); }
    @Override public long evictions() { return delegate.evictions(); }
}
