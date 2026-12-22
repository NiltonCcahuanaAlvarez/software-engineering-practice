package com.example.reservations.application.port.out;
import com.example.reservations.domain.model.*;
import java.util.*;
/** Lee referencias existentes; reservar no crea ni sobrescribe datos maestros compartidos. */
public interface BookingCatalog {
    Optional<Usuario> findUsuario(Long id);
    Optional<Itinerario> findItinerario(Long id);
    List<Pasajero> findPasajeros(Set<Long> ids);
}
