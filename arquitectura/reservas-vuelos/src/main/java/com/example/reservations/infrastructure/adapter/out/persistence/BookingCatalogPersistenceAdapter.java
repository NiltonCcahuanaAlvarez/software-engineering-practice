package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import com.example.reservations.application.port.out.BookingCatalog;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
@Component
@Transactional(readOnly = true, timeout = 1)
public class BookingCatalogPersistenceAdapter implements BookingCatalog {
    private final UsuarioRepository usuarios;
    private final ItinerarioRepository itinerarios;
    private final PasajeroRepository pasajeros;
    private final PersistenceMapper mapper;
    public BookingCatalogPersistenceAdapter(UsuarioRepository usuarios, ItinerarioRepository itinerarios,
                                             PasajeroRepository pasajeros, PersistenceMapper mapper) {
        this.usuarios = usuarios; this.itinerarios = itinerarios; this.pasajeros = pasajeros; this.mapper = mapper;
    }
    @Override public Optional<Usuario> findUsuario(Long id) {
        RequestBudget.checkpoint();
        return usuarios.findById(id).map(mapper::toDomain);
    }
    @Override public Optional<Itinerario> findItinerario(Long id) {
        RequestBudget.checkpoint();
        return itinerarios.findWithSegmentosById(id).map(mapper::toDomain);
    }
    @Override public List<Pasajero> findPasajeros(Set<Long> ids) {
        RequestBudget.checkpoint();
        return pasajeros.findAllById(ids).stream().map(mapper::toDomain).toList();
    }
}
