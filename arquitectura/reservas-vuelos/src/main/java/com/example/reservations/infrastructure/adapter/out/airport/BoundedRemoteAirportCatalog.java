package com.example.reservations.infrastructure.adapter.out.airport;
import com.example.reservations.application.port.out.AirportCatalog;
import com.example.reservations.application.exception.ExternalCatalogException;
import java.util.concurrent.Semaphore;
public final class BoundedRemoteAirportCatalog implements AirportCatalog {
    private final CityLookupClient client;
    private final Semaphore permits;
    public BoundedRemoteAirportCatalog(CityLookupClient client, int maxConcurrent) {
        if (maxConcurrent < 1) throw new IllegalArgumentException("Límite inválido");
        this.client = java.util.Objects.requireNonNull(client); permits = new Semaphore(maxConcurrent);
    }
    @Override public boolean exists(String code) {
        if (!permits.tryAcquire()) throw new ExternalCatalogException(ExternalCatalogException.Kind.SATURATED, null);
        try { return client.exists(code); } finally { permits.release(); }
    }
}
