package com.example.reservations.infrastructure.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Referencia opaca de un actor para logs y límites (docs/19-observabilidad.md §3.3). Antes era un SHA-256 sin sal del
 * {@code emisor|sub}: con un {@code sub} corto o conocido se invierte con un diccionario. Ahora es un HMAC-SHA-256 con una
 * clave de configuración ({@code reservations.security.actor-ref-key}); sin clave se genera una al azar por proceso, lo que
 * es seguro pero hace que la referencia cambie entre reinicios e instancias.
 */
public final class ActorRefs {
    private final byte[] key;
    private final boolean stable;

    private ActorRefs(byte[] key, boolean stable) { this.key = key; this.stable = stable; }

    public static ActorRefs withKey(String configured) {
        if (configured == null || configured.isBlank()) return ephemeral();
        return new ActorRefs(configured.getBytes(StandardCharsets.UTF_8), true);
    }
    public static ActorRefs ephemeral() {
        byte[] random = new byte[32];
        new SecureRandom().nextBytes(random);
        return new ActorRefs(random, false);
    }

    /** ¿La referencia es la misma entre reinicios e instancias? Sólo si hay una clave configurada. */
    public boolean stable() { return stable; }

    /** HMAC completo: sirve de clave del límite de peticiones (sin colisiones prácticas). */
    public String key(String source) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(source.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) { throw new IllegalStateException(ex); }
    }

    /** Los primeros 12 caracteres hexadecimales: suficiente para agrupar en un log y no para reconstruir nada. */
    public static String ref(String key) { return key.substring(0, 12); }
}
