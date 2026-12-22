package com.example.reservations.application.service;
import com.example.reservations.application.port.in.*;
import com.example.reservations.application.port.out.*;
import com.example.reservations.application.exception.ForbiddenOperationException;
import com.example.reservations.domain.model.*;
import com.example.reservations.domain.exception.*;
/** Política de propiedad sin dependencias de Spring Security. El único bean de casos de uso es este. */
public final class AuthorizedReservationService implements ReservationUseCases, ListReservationsUseCase {
    private final ReservationUseCases core;
    private final ListReservationsUseCase listing;
    private final ActorProvider actors;
    private final IdentityAccess access;
    public AuthorizedReservationService(ReservationUseCases core, ListReservationsUseCase listing, ActorProvider actors, IdentityAccess access) {
        this.core = core; this.listing = listing; this.actors = actors; this.access = access;
    }
    @Override public Reserva find(Long id) {
        long actor = actors.currentUserId();
        Reserva result = core.find(id);
        result.requireOwner(actor);
        return result;
    }
    private void validate(DatosReserva data, long actor) {
        if (data.usuarioId() != actor) throw new ForbiddenOperationException();
        if (data.pasajeroIds().size() > 9) throw new DomainException("Demasiados pasajeros");
        if (!access.canUsePassengers(actor, data.pasajeroIds())) throw new ReferenceNotFoundException("pasajeros", "no disponible");
    }
    @Override public Reserva create(DatosReserva data, String key) {
        long actor = actors.currentUserId(); validate(data, actor);
        return core.create(new DatosReserva(actor, data.itinerarioId(), data.pasajeroIds()), key);
    }
    @Override public Reserva modify(Long id, long version, DatosReserva data) {
        Reserva owned = find(id);
        validate(data, owned.usuario().id());
        return core.modify(id, version, data);
    }
    @Override public Reserva cancel(Long id, long version) { find(id); return core.cancel(id, version); }
    @Override public ReservationPage list(ReservationQuery query) {
        long actor = actors.currentUserId();
        if (query.usuarioId() != null && query.usuarioId() != actor) throw new ForbiddenOperationException();
        return listing.list(new ReservationQuery(actor, query.estado(), query.limite(), query.cursor()));
    }
}
