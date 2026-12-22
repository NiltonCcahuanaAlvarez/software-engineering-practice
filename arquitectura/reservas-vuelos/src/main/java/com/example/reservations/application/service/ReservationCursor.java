package com.example.reservations.application.service;
import com.example.reservations.application.port.in.ReservationQuery;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
/** Cursor de navegación, no una credencial ni un mecanismo de autorización. */
final class ReservationCursor {
    private ReservationCursor() {}
    static String encode(long afterId, ReservationQuery query) {
        String payload = "v1|" + afterId + "|" + filters(query);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    }
    static long decode(ReservationQuery query) {
        if (query.cursor() == null) return 0;
        try {
            String text = new String(Base64.getUrlDecoder().decode(query.cursor()), StandardCharsets.UTF_8);
            String[] parts = text.split("\\|", -1);
            if (parts.length != 5 || !parts[0].equals("v1")) throw new IllegalArgumentException();
            long after = Long.parseLong(parts[1]);
            if (after <= 0 || !encode(after, query).equals(query.cursor())) throw new IllegalArgumentException();
            return after;
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Cursor inválido o incompatible con los filtros");
        }
    }
    private static String filters(ReservationQuery query) {
        return (query.usuarioId() == null ? "-" : query.usuarioId()) + "|"
                + (query.estado() == null ? "-" : query.estado().name()) + "|" + query.limite();
    }
}
