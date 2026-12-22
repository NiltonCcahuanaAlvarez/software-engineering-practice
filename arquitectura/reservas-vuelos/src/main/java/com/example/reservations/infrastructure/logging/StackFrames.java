package com.example.reservations.infrastructure.logging;

import java.util.Arrays;
import java.util.List;

/**
 * Las primeras líneas de la traza SIN el mensaje de la excepción (docs/19-observabilidad.md §3.3). Un 500 necesita decir
 * dónde ocurrió, pero el mensaje de una excepción de Hibernate o de un cliente HTTP puede incluir SQL, parámetros o URLs
 * con credenciales; adjuntar el {@code Throwable} al log los escribiría en {@code error.message}.
 */
public final class StackFrames {
    private StackFrames() { }

    /** Causa raíz de la cadena (con protección contra ciclos). */
    public static Throwable root(Throwable error) {
        Throwable root = error;
        for (int depth = 0; root.getCause() != null && root.getCause() != root && depth < 20; depth++) root = root.getCause();
        return root;
    }

    /** {@code Clase.método(Archivo:línea)} de los primeros {@code max} marcos de la traza. */
    public static List<String> top(Throwable error, int max) {
        return Arrays.stream(error.getStackTrace()).limit(max)
                .map(frame -> frame.getClassName() + "." + frame.getMethodName() + "(" + frame.getFileName() + ":" + frame.getLineNumber() + ")")
                .toList();
    }
}
