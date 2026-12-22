package com.example.reservations.infrastructure.observability;

import com.example.reservations.application.port.out.BookingCatalog;
import com.example.reservations.domain.model.Itinerario;
import com.example.reservations.domain.model.Pasajero;
import com.example.reservations.domain.model.Usuario;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/** Carga al tramo "lecturas previas" del plazo de la petición el tiempo de cada lectura de referencias. */
public final class ObservedBookingCatalog implements BookingCatalog {
    private final BookingCatalog delegate;

    public ObservedBookingCatalog(BookingCatalog delegate) { this.delegate = delegate; }

    private static <T> T timed(Supplier<T> read) {
        long started = System.nanoTime();
        try { return read.get(); }
        finally { RequestBudget.chargeStage(RequestBudget.Stage.READS, System.nanoTime() - started); }
    }
    @Override public Optional<Usuario> findUsuario(Long id) { return timed(() -> delegate.findUsuario(id)); }
    @Override public Optional<Itinerario> findItinerario(Long id) { return timed(() -> delegate.findItinerario(id)); }
    @Override public List<Pasajero> findPasajeros(Set<Long> ids) { return timed(() -> delegate.findPasajeros(ids)); }
}
