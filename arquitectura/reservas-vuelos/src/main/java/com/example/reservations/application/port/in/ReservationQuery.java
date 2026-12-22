package com.example.reservations.application.port.in;
import com.example.reservations.domain.model.Reserva;
public record ReservationQuery(Long usuarioId, Reserva.Estado estado, int limite, String cursor) {
    public ReservationQuery {
        if (usuarioId != null && usuarioId <= 0) throw new IllegalArgumentException("Usuario inválido");
        if (limite < 1 || limite > 100) throw new IllegalArgumentException("Límite inválido");
        if (cursor != null && (cursor.isBlank() || cursor.length() > 2048))
            throw new IllegalArgumentException("Cursor inválido");
    }
}
