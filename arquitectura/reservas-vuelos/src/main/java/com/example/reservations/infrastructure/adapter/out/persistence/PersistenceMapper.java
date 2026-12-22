package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import org.springframework.stereotype.Component;
import java.util.*;
/** Mapeo explícito; los objetos JPA nunca forman parte de un puerto del dominio. */
@Component
public class PersistenceMapper {
    public Usuario toDomain(UsuarioJpa e) { return new Usuario(e.getId()); }
    public Pasajero toDomain(PasajeroJpa e) {
        return new Pasajero(e.getId(), e.getNombre(), e.getApellido(), e.getFechaNacimiento());
    }
    public Segmento toDomain(SegmentoJpa e) {
        return new Segmento(e.getId(), e.getOrigen(), e.getDestino(), e.getAerolinea(), e.getFecha());
    }
    public Itinerario toDomain(ItinerarioJpa e) {
        return new Itinerario(e.getId(), e.getPrecio(), e.getMoneda(), e.getSegmentos().stream()
                .map(s -> new ItinerarioSegmento(toDomain(s.getSegmento()), s.getOrden())).toList());
    }
    public Reserva toDomain(ReservaJpa e) {
        return new Reserva(e.getId(), toDomain(e.getUsuario()), toDomain(e.getItinerario()),
                e.getPasajeros().stream().map(this::toDomain).toList(), e.getIdempotencyKey(),
                Reserva.Estado.valueOf(e.getEstado()), e.getVersion());
    }
    // Snapshots inversos útiles para importación; no se guardan en cascada desde reservas.
    public UsuarioJpa toJpa(Usuario d) {
        UsuarioJpa e = new UsuarioJpa(); e.id = d.id(); return e;
    }
    public PasajeroJpa toJpa(Pasajero d) {
        PasajeroJpa e = new PasajeroJpa();
        e.id = d.id(); e.nombre = d.nombre(); e.apellido = d.apellido(); e.fechaNacimiento = d.fechaNacimiento();
        return e;
    }
    public SegmentoJpa toJpa(Segmento d) {
        SegmentoJpa e = new SegmentoJpa();
        e.id = d.id(); e.origen = d.origen(); e.destino = d.destino(); e.aerolinea = d.aerolinea(); e.fecha = d.fecha();
        return e;
    }
    public ItinerarioJpa toJpa(Itinerario d) {
        ItinerarioJpa e = new ItinerarioJpa();
        e.id = d.id(); e.precio = d.precio(); e.moneda = d.moneda();
        for (ItinerarioSegmento tramo : d.segmentos()) {
            ItinerarioSegmentoJpa link = new ItinerarioSegmentoJpa();
            link.id = new ItinerarioSegmentoId(d.id(), tramo.segmento().id());
            link.itinerario = e; link.segmento = toJpa(tramo.segmento()); link.orden = tramo.orden();
            e.segmentos.add(link);
        }
        return e;
    }
    /** Las referencias recibidas deben ser managed/getReference; no persiste datos maestros. */
    public ReservaJpa newEntity(Reserva d, UsuarioJpa usuario, ItinerarioJpa itinerario, Set<PasajeroJpa> pasajeros) {
        ReservaJpa e = new ReservaJpa();
        e.idempotencyKey = d.idempotencyKey();
        apply(d, e, usuario, itinerario, pasajeros);
        return e;
    }
    public void apply(Reserva d, ReservaJpa e, UsuarioJpa usuario, ItinerarioJpa itinerario, Set<PasajeroJpa> pasajeros) {
        e.usuario = usuario; e.itinerario = itinerario; e.estado = d.estado().name();
        if (!e.pasajeros.equals(pasajeros)) {
            e.pasajeros.clear();
            e.pasajeros.addAll(pasajeros);
        }
        // Hibernate administra @Version; no copiar la versión incrementada del dominio.
    }
}
