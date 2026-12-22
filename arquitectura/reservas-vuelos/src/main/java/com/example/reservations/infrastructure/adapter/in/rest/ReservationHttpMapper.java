package com.example.reservations.infrastructure.adapter.in.rest;
import com.example.reservations.domain.model.*;
import com.example.reservations.application.port.in.ReservationPage;
import org.springframework.stereotype.Component;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;
@Component
public class ReservationHttpMapper {
    public long id(String value) {
        try {
            long parsed = Long.parseLong(value);
            if (parsed <= 0 || !Long.toString(parsed).equals(value)) throw new IllegalArgumentException();
            return parsed;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Identificador inválido");
        }
    }
    public DatosReserva toCommand(CrearReservaRequest request) {
        return new DatosReserva(id(request.usuarioId()), id(request.itinerarioId()), ids(request.pasajeroIds()));
    }
    public DatosReserva toCommand(Long ownerId, ActualizarReservaRequest request) {
        return new DatosReserva(ownerId, id(request.itinerarioId()), ids(request.pasajeroIds()));
    }
    private Set<Long> ids(List<String> values) { return values.stream().map(this::id).collect(Collectors.toSet()); }
    public ReservaResponse toResponse(Reserva source) {
        var itinerary = source.itinerario();
        return new ReservaResponse(source.id().toString(), EstadoReserva.valueOf(source.estado().name()),
                Long.toString(source.version()), new ReservaResponse.UsuarioResponse(source.usuario().id().toString()),
                new ReservaResponse.ItinerarioResponse(itinerary.id().toString(),
                        new ReservaResponse.PrecioResponse(itinerary.precio().toPlainString(), itinerary.moneda()),
                        itinerary.segmentos().stream().map(link -> {
                            Segmento s = link.segmento();
                            return new ReservaResponse.SegmentoResponse(s.id().toString(), link.orden(),
                                    s.origen(), s.destino(), s.aerolinea(), s.fecha().toInstant(ZoneOffset.UTC));
                        }).toList()),
                source.pasajeros().stream().map(p -> new ReservaResponse.PasajeroResponse(p.id().toString(),
                        p.nombre(), p.apellido(), p.fechaNacimiento())).toList());
    }
    public PaginaReservasResponse toResponse(ReservationPage page) {
        return new PaginaReservasResponse(page.items().stream().map(this::toResponse).toList(), page.siguienteCursor());
    }
}
