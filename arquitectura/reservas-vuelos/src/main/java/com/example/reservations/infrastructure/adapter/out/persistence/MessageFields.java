package com.example.reservations.infrastructure.adapter.out.persistence;
import java.time.Instant;
import java.util.UUID;

/** Lectura tolerante de los campos de un mensaje del outbox/inbox: un valor ausente o malformado es null, nunca un fallo. */
final class MessageFields {
    private MessageFields() { }
    static UUID uuid(Object value) {
        if (value == null) return null;
        try { return UUID.fromString(value.toString()); } catch (IllegalArgumentException notUuid) { return null; }
    }
    /** Jackson escribe un Instant como texto ISO-8601 o como segundos (con decimales) según la configuración. */
    static Instant instant(Object value) {
        if (value == null) return null;
        String text = value.toString();
        try { return Instant.parse(text); }
        catch (RuntimeException notIso) {
            try {
                var seconds = new java.math.BigDecimal(text);
                long whole = seconds.longValue();
                return Instant.ofEpochSecond(whole, seconds.subtract(java.math.BigDecimal.valueOf(whole)).movePointRight(9).longValue());
            } catch (RuntimeException notNumber) { return null; }
        }
    }
}
