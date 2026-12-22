package com.example.reservations.application.port.in;
import com.example.reservations.domain.model.Reserva;
import java.util.List;
public record ReservationPage(List<Reserva> items, String siguienteCursor) {
    public ReservationPage { items = List.copyOf(items); }
}
