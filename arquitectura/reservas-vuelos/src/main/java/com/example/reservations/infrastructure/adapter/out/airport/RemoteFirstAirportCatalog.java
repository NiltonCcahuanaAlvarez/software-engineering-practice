package com.example.reservations.infrastructure.adapter.out.airport;

import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.application.port.out.AirportCatalog;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.SATURATED;

/** API primero; caché vigente sólo como respaldo técnico. Sin colas de espera ni reintentos. */
public final class RemoteFirstAirportCatalog implements AirportCatalog {
    private final CityLookupClient remote;
    private final CityLookupCache cache;
    private final Semaphore permits;
    public RemoteFirstAirportCatalog(CityLookupClient remote, CityLookupCache cache, int maxConcurrent) {
        this.remote = Objects.requireNonNull(remote);
        this.cache = Objects.requireNonNull(cache);
        if (maxConcurrent < 1) throw new IllegalArgumentException("Concurrencia inválida");
        this.permits = new Semaphore(maxConcurrent);
    }
    @Override public boolean exists(String code) {
        if (!permits.tryAcquire()) return fallback(code, new ExternalCatalogException(SATURATED, null));
        try {
            boolean exists = remote.exists(code);
            cache.put(code, exists); // Una ausencia confirmada también reemplaza una entrada positiva anterior.
            return exists;
        } catch (ExternalCatalogException ex) {
            if (!ex.permitsCacheFallback()) throw ex;
            return fallback(code, ex);
        } finally {
            permits.release();
        }
    }
    private boolean fallback(String code, ExternalCatalogException failure) {
        return cache.get(code).orElseThrow(() -> failure);
    }
}
