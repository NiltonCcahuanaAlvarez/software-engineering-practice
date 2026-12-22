package com.example.reservations.application.service;
import com.example.reservations.application.port.in.*;
import com.example.reservations.application.port.out.ReservationQueryPort;
import com.example.reservations.domain.model.Reserva;
import java.util.*;
public final class ListReservationsService implements ListReservationsUseCase {
    private final ReservationQueryPort queryPort;
    public ListReservationsService(ReservationQueryPort queryPort) { this.queryPort = Objects.requireNonNull(queryPort); }
    @Override public ReservationPage list(ReservationQuery query) {
        Objects.requireNonNull(query);
        long after = ReservationCursor.decode(query);
        List<Reserva> fetched = queryPort.findAfter(query.usuarioId(), query.estado(), after, query.limite() + 1);
        boolean hasMore = fetched.size() > query.limite();
        List<Reserva> items = fetched.subList(0, Math.min(fetched.size(), query.limite()));
        String next = hasMore ? ReservationCursor.encode(items.getLast().id(), query) : null;
        return new ReservationPage(items, next);
    }
}
