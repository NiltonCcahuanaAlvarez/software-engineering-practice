package com.example.reservations.infrastructure.resilience;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.Locale;
import java.util.concurrent.TimeoutException;

/**
 * Categoría CERRADA de un fallo, para usarla como etiqueta de una métrica (auditoría O-15). Antes tres contadores usaban el
 * nombre de la clase de la excepción: un conjunto acotado sólo por lo que hay en el classpath. La clase concreta sigue
 * yendo al log ({@code errorClass}), que sí admite cualquier valor.
 */
public enum ErrorCategory {
    TIMEOUT, POOL, CONNECTION, DATABASE, BROKER, DEFECT, OTHER;

    public String label() { return name().toLowerCase(Locale.ROOT); }

    public static ErrorCategory of(Throwable error) {
        ErrorCategory fallback = OTHER;
        int depth = 0;
        for (Throwable t = error; t != null && depth < 20; t = t.getCause() == t ? null : t.getCause(), depth++) {
            String name = t.getClass().getName();
            if (t instanceof SocketTimeoutException || t instanceof TimeoutException || t instanceof org.springframework.dao.QueryTimeoutException
                    || t instanceof org.springframework.transaction.TransactionTimedOutException || name.endsWith("TransactionException") && String.valueOf(t.getMessage()).contains("timeout"))
                return TIMEOUT;
            if (t instanceof org.springframework.jdbc.CannotGetJdbcConnectionException || name.contains("SQLTransientConnectionException")) return POOL;
            if (name.contains("AlreadyClosedException") || name.contains("ShutdownSignalException")) return BROKER;
            if (t instanceof java.net.ConnectException || t instanceof java.sql.SQLNonTransientConnectionException || t instanceof IOException) return CONNECTION;
            if (t instanceof org.springframework.dao.DataAccessException) fallback = DATABASE;
            else if ((t instanceof IllegalStateException || t instanceof IllegalArgumentException || t instanceof NullPointerException
                    || t instanceof ClassCastException || t instanceof ArithmeticException) && fallback == OTHER) fallback = DEFECT;
        }
        return fallback;
    }
}
