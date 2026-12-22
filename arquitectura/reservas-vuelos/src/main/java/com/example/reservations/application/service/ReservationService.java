package com.example.reservations.application.service;
import com.example.reservations.domain.model.*;
import com.example.reservations.application.port.in.ReservationUseCases;
import com.example.reservations.application.port.out.*;
import com.example.reservations.domain.exception.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
public final class ReservationService implements ReservationUseCases {
    private static final Logger LOG = LoggerFactory.getLogger(ReservationService.class);
    private final ReservationStore store;
    private final BookingCatalog catalog;
    private final AirportCatalog airports;
    private final Clock clock;
    private final java.util.function.Supplier<Long> actor;
    public ReservationService(ReservationStore store, BookingCatalog catalog, AirportCatalog airports, Clock clock) {
        this(store, catalog, airports, clock, () -> null);
    }
    public ReservationService(ReservationStore store, BookingCatalog catalog, AirportCatalog airports, Clock clock, java.util.function.Supplier<Long> actor) {
        this.actor = Objects.requireNonNull(actor);
        this.store = Objects.requireNonNull(store);
        this.catalog = Objects.requireNonNull(catalog);
        this.airports = Objects.requireNonNull(airports);
        this.clock = Objects.requireNonNull(clock);
    }
    /**
     * Idempotente por (usuario, clave): repetir la misma solicitud devuelve la reserva ya creada, sin llamar al catálogo,
     * sin escribir y sin emitir otro evento. Usar la clave con una solicitud distinta es un conflicto. Así un cliente
     * que perdió la respuesta (corte de red, despliegue, 503 tras el commit) puede reintentar sin duplicar la reserva.
     */
    @Override public Reserva create(DatosReserva datos, String idempotencyKey) {
        Objects.requireNonNull(datos);
        Optional<Reserva> previous = store.findByIdempotencyKey(datos.usuarioId(), idempotencyKey);
        if (previous.isPresent()) return replayOrConflict(previous.get(), datos);
        Reserva nueva = resolve(datos, idempotencyKey);
        try {
            return persist(nueva, -1, ReservationEvent.Type.CREATED);
        } catch (DuplicateReservationException race) {
            // Otra petición con la misma clave ganó entre la consulta y la inserción: se resuelve igual que arriba.
            return store.findByIdempotencyKey(datos.usuarioId(), idempotencyKey)
                    .map(existing -> replayOrConflict(existing, datos)).orElseThrow(() -> race);
        }
    }
    private static Reserva replayOrConflict(Reserva existing, DatosReserva datos) {
        boolean sameRequest = existing.usuario().id().equals(datos.usuarioId())
                && existing.itinerario().id().equals(datos.itinerarioId())
                && existing.pasajeros().stream().map(Pasajero::id).collect(Collectors.toSet()).equals(datos.pasajeroIds());
        if (!sameRequest) throw new DuplicateReservationException();
        // Un hecho distinto de "creada": no hubo escritura ni evento (docs/19 §3.1).
        LOG.atInfo().addKeyValue("event", "reservation.replayed").addKeyValue("reservationId", existing.id())
                .addKeyValue("version", existing.version()).log("Alta repetida con la misma clave; se devuelve la reserva existente");
        return existing;
    }
    @Override public Reserva find(Long id) {
        if (Objects.requireNonNull(id) <= 0) throw new IllegalArgumentException("ID inválido");
        return store.findById(id).orElseThrow(() -> new ReservationNotFoundException(id));
    }
    @Override public Reserva modify(Long id, long expectedVersion, DatosReserva datos) {
        Reserva actual = current(id, expectedVersion);
        if (actual.estado() == Reserva.Estado.CANCELADA) throw new ReservationNotModifiableException();
        Reserva resolved = resolve(datos, actual.idempotencyKey());
        Reserva changed = actual.modificar(resolved.usuario(), resolved.itinerario(), resolved.pasajeros());
        if (changed == actual) return actual;
        return persist(changed, expectedVersion, ReservationEvent.Type.MODIFIED);
    }
    @Override public Reserva cancel(Long id, long expectedVersion) {
        Reserva actual = current(id, expectedVersion);
        Reserva changed = actual.cancelar();
        if (changed == actual) return actual;
        return persist(changed, expectedVersion, ReservationEvent.Type.CANCELLED);
    }
    private Reserva current(Long id, long expectedVersion) {
        if (expectedVersion < 0) throw new IllegalArgumentException("Versión esperada negativa");
        Reserva actual = find(id);
        if (actual.version() != expectedVersion) throw new VersionConflictException();
        return actual;
    }
    private Reserva resolve(DatosReserva datos, String key) {
        Objects.requireNonNull(datos);
        Usuario usuario = catalog.findUsuario(datos.usuarioId())
                .orElseThrow(() -> new ReferenceNotFoundException("usuario", datos.usuarioId()));
        Itinerario itinerario = catalog.findItinerario(datos.itinerarioId())
                .orElseThrow(() -> new ReferenceNotFoundException("itinerario", datos.itinerarioId()));
        List<Pasajero> pasajeros = catalog.findPasajeros(datos.pasajeroIds());
        Set<Long> encontrados = pasajeros.stream().map(Pasajero::id).collect(Collectors.toSet());
        if (!encontrados.equals(datos.pasajeroIds()))
            throw new ReferenceNotFoundException("pasajeros", datos.pasajeroIds());
        LocalDateTime ahora = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        Set<String> verificados = new HashSet<>();
        for (ItinerarioSegmento tramo : itinerario.segmentos()) {
            Segmento segmento = tramo.segmento();
            if (!segmento.fecha().isAfter(ahora)) throw new IllegalArgumentException("El segmento debe salir en el futuro");
            for (String code : List.of(segmento.origen(), segmento.destino())) {
                if (verificados.add(code) && !airports.exists(code)) throw new UnknownAirportException(code);
            }
        }
        return Reserva.crear(usuario, itinerario, pasajeros, key);
    }
    private Reserva persist(Reserva reserva, long expectedVersion, ReservationEvent.Type type) {
        UUID eventId = UUID.randomUUID();
        Reserva saved = store.saveWithEvent(reserva, expectedVersion,
                new ReservationEvent(eventId, type, reserva, clock.instant(), actor.get()));
        // Registrado sólo tras el éxito de la escritura (reserva + evento + auditoría van en una transacción).
        String name = switch (type) { case CREATED -> "reservation.created"; case MODIFIED -> "reservation.modified"; case CANCELLED -> "reservation.cancelled"; };
        String message = switch (type) { case CREATED -> "Reserva creada"; case MODIFIED -> "Reserva modificada"; case CANCELLED -> "Reserva cancelada"; };
        LOG.atInfo().addKeyValue("event", name).addKeyValue("reservationId", saved.id()).addKeyValue("version", saved.version())
                .addKeyValue("messageId", eventId).log(message);
        return saved;
    }
}
