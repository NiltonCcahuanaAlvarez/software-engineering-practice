package com.example.reservations.infrastructure.resilience;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.transaction.TransactionException;
import java.io.IOException;
import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientException;

/**
 * ¿Un fallo de acceso a datos habla de la DISPONIBILIDAD de la base (caída, saturación, timeout, conexión cortada) o de un
 * defecto (SQL inválido, violación de integridad)? Lo primero es un 503 reintentable; lo segundo, un 500 que hay que corregir.
 *
 * <p>Spring traduce la mayoría de las caídas a excepciones tipadas, pero una conexión cortada A MITAD de una consulta llega
 * como {@code JpaSystemException} (sin tipo útil) con la causa real —SQLSTATE 08xxx, 57P0x, un EOF— varios niveles abajo
 * (auditoría H10: el reinicio de PostgreSQL dejó una respuesta 500 entre decenas de 503). Por eso se recorre la cadena de causas.
 *
 * <p>{@code org.hibernate.TransactionException} (p. ej. "transaction timeout expired", el tope de 1 s de la transacción) es otra
 * clase que la de Spring y llegaba sin traducir como 500 bajo carga (medido en la ráfaga de 64 de H10): es un timeout, es disponibilidad.
 */
public final class DataAccessFailures {
    private DataAccessFailures() {}

    public static boolean isAvailability(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof com.fasterxml.jackson.core.JsonProcessingException) return false; // un defecto de serialización no es una caída
            if (t instanceof TransientDataAccessException || t instanceof DataAccessResourceFailureException
                    || t instanceof TransactionException || t instanceof org.hibernate.TransactionException
                    || t instanceof SQLTransientException
                    || t instanceof SQLNonTransientConnectionException || t instanceof IOException) return true;
            if (t instanceof SQLException sql && availabilityState(sql.getSQLState())) return true;
        }
        return false;
    }

    /** 08xxx conexión; 57P01/02/03 apagado, caída o "aún no acepta conexiones"; 53300 demasiadas conexiones. */
    private static boolean availabilityState(String state) {
        return state != null && (state.startsWith("08") || state.startsWith("57P0") || state.equals("53300"));
    }
}
