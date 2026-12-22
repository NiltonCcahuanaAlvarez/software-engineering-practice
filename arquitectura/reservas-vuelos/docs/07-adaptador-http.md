# 07 — Adaptador HTTP: entrega completa

Proyecto Maven Java 21 / Spring Boot 3.5.16. Este documento contiene el inventario agrupado y el contenido completo de los archivos actuales, incluidos los trasladados de paquete y sus pruebas.

## Decisiones y compatibilidad

- Se conserva el paquete base real `com.example.reservations`; el repositorio no tenía los puertos individuales `com.ejemplo` citados en el requerimiento.
- `domain.port` y `domain.service` se trasladan a `application.port` y `application.service`; `adapter` y `config` se trasladan a `infrastructure.adapter` y `infrastructure.config`. Se retiran las clases de las ubicaciones anteriores; no deben mantenerse duplicadas.
- Se mantienen las firmas de `ReservationUseCases`. Se añaden `ListReservationsUseCase`, `ReservationQuery`, `ReservationPage` y `ReservationQueryPort`, sin tipos Spring/JPA.
- Se implementan POST/GET/listado/PUT/DELETE. No existe un caso de confirmación ni un worker de notificaciones en este repositorio; no se inventan endpoints adicionales.
- El YAML 1.1.0 incorpora las exigencias nuevas: If-Match en lugar de revisionEsperada y ProblemDetail en lugar del error anterior. Estos cambios no son compatibles con clientes del contrato de diseño 1.0.0.
- Se usa 409 para If-Match desactualizado por requisito del requerimiento, aunque HTTP normalmente utiliza 412.
- La cancelación repetida con ETag vigente conserva la semántica idempotente del núcleo existente. La reserva cancelada no admite PUT.
- Los errores reales `VersionConflictException` y `ReferenceNotFoundException` se traducen sin renombrar puertos existentes. Usuario/aeropuerto desconocido produce 400; otras referencias inexistentes, 404. Se añaden DomainException y ReservationNotModifiableException para distinguir errores del dominio.

## Verificación

Desde la carpeta que contiene `pom.xml`:

```powershell
.\mvnw.cmd clean verify
.\scripts\docker-dev.ps1 Test
.\scripts\docker-dev.ps1 Run
```

Test ejecuta unitarias e integración con PostgreSQL de Docker Desktop. Run mantiene Tomcat activo en 8080. Swagger: http://localhost:8080/swagger-ui/index.html. OpenAPI: /v3/api-docs y /v3/api-docs.yaml. No se necesitan PostgreSQL instalado en Windows ni datos maestros para arrancar; sí se necesitan maestros existentes para crear reservas.

## Inventario por paquete

### Principal: com.example.reservations

- `src/main/java/com/example/reservations/ReservationsApplication.java`



### Principal: com.example.reservations.application.port.in

- `src/main/java/com/example/reservations/application/port/in/ListReservationsUseCase.java`

- `src/main/java/com/example/reservations/application/port/in/ReservationPage.java`

- `src/main/java/com/example/reservations/application/port/in/ReservationQuery.java`

- `src/main/java/com/example/reservations/application/port/in/ReservationUseCases.java`



### Principal: com.example.reservations.application.port.out

- `src/main/java/com/example/reservations/application/port/out/AirportCatalog.java`

- `src/main/java/com/example/reservations/application/port/out/BookingCatalog.java`

- `src/main/java/com/example/reservations/application/port/out/NotificationGateway.java`

- `src/main/java/com/example/reservations/application/port/out/ReservationQueryPort.java`

- `src/main/java/com/example/reservations/application/port/out/ReservationStore.java`



### Principal: com.example.reservations.application.service

- `src/main/java/com/example/reservations/application/service/ListReservationsService.java`

- `src/main/java/com/example/reservations/application/service/ReservationCursor.java`

- `src/main/java/com/example/reservations/application/service/ReservationService.java`



### Principal: com.example.reservations.domain.exception

- `src/main/java/com/example/reservations/domain/exception/DomainException.java`

- `src/main/java/com/example/reservations/domain/exception/DuplicateReservationException.java`

- `src/main/java/com/example/reservations/domain/exception/PersistenceException.java`

- `src/main/java/com/example/reservations/domain/exception/ReferenceNotFoundException.java`

- `src/main/java/com/example/reservations/domain/exception/ReservationNotFoundException.java`

- `src/main/java/com/example/reservations/domain/exception/ReservationNotModifiableException.java`

- `src/main/java/com/example/reservations/domain/exception/UnknownAirportException.java`

- `src/main/java/com/example/reservations/domain/exception/VersionConflictException.java`



### Principal: com.example.reservations.domain.model

- `src/main/java/com/example/reservations/domain/model/DatosReserva.java`

- `src/main/java/com/example/reservations/domain/model/Itinerario.java`

- `src/main/java/com/example/reservations/domain/model/ItinerarioSegmento.java`

- `src/main/java/com/example/reservations/domain/model/Pasajero.java`

- `src/main/java/com/example/reservations/domain/model/Reglas.java`

- `src/main/java/com/example/reservations/domain/model/Reserva.java`

- `src/main/java/com/example/reservations/domain/model/ReservationEvent.java`

- `src/main/java/com/example/reservations/domain/model/Segmento.java`

- `src/main/java/com/example/reservations/domain/model/Usuario.java`



### Principal: com.example.reservations.infrastructure.adapter.in.rest

- `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ActualizarReservaRequest.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ApiProblem.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/CrearReservaRequest.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/EstadoReserva.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/package-info.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/PaginaReservasResponse.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservaResponse.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationController.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationEtags.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationExceptionHandler.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationHttpMapper.java`



### Principal: com.example.reservations.infrastructure.adapter.out.airport

- `src/main/java/com/example/reservations/infrastructure/adapter/out/airport/ConfiguredAirportCatalog.java`



### Principal: com.example.reservations.infrastructure.adapter.out.notification

- `src/main/java/com/example/reservations/infrastructure/adapter/out/notification/package-info.java`



### Principal: com.example.reservations.infrastructure.adapter.out.persistence

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/BookingCatalogPersistenceAdapter.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ItinerarioJpa.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ItinerarioRepository.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ItinerarioSegmentoId.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ItinerarioSegmentoJpa.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/OutboxJpa.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/PasajeroJpa.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/PasajeroRepository.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/PersistenceMapper.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ReservaJpa.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ReservaRepository.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ReservationPersistenceAdapter.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ReservationQueryPersistenceAdapter.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/SegmentoJpa.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/UsuarioJpa.java`

- `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/UsuarioRepository.java`



### Principal: com.example.reservations.infrastructure.config

- `src/main/java/com/example/reservations/infrastructure/config/OpenApiConfiguration.java`

- `src/main/java/com/example/reservations/infrastructure/config/ReservationConfiguration.java`

- `src/main/java/com/example/reservations/infrastructure/config/RestJsonConfiguration.java`



### Pruebas: com.example.reservations

- `src/test/java/com/example/reservations/ArchitectureTest.java`

- `src/test/java/com/example/reservations/TestFixtures.java`



### Pruebas: com.example.reservations.application.service

- `src/test/java/com/example/reservations/application/service/ListReservationsServiceTest.java`

- `src/test/java/com/example/reservations/application/service/ReservationServiceTest.java`



### Pruebas: com.example.reservations.domain.model

- `src/test/java/com/example/reservations/domain/model/ModelTest.java`



### Pruebas: com.example.reservations.infrastructure.adapter.in.rest

- `src/test/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationControllerTest.java`



### Pruebas: com.example.reservations.infrastructure.adapter.out.airport

- `src/test/java/com/example/reservations/infrastructure/adapter/out/airport/ConfiguredAirportCatalogTest.java`



### Pruebas: com.example.reservations.infrastructure.adapter.out.persistence

- `src/test/java/com/example/reservations/infrastructure/adapter/out/persistence/PersistenceMapperTest.java`

- `src/test/java/com/example/reservations/infrastructure/adapter/out/persistence/PostgresPersistenceIT.java`

- `src/test/java/com/example/reservations/infrastructure/adapter/out/persistence/ReservationPersistenceAdapterTest.java`



### Pruebas: com.example.reservations.infrastructure.config

- `src/test/java/com/example/reservations/infrastructure/config/ReservationConfigurationTest.java`



### Recursos, contrato y configuración

- `.env.example`

- `compose.yaml`

- `docs/api/openapi.yaml`

- `pom.xml`

- `README.md`

- `scripts/docker-dev.ps1`

- `src/main/resources/application.properties`

- `src/main/resources/db/migration/V1__normalized_booking_model.sql`

- `src/main/resources/db/migration/V2__currency_version_status_and_outbox.sql`

- `src/test/resources/mockito-extensions/org.mockito.plugins.MockMaker`



## Contenido completo

### Principal: com.example.reservations

#### `src/main/java/com/example/reservations/ReservationsApplication.java`


````java
package com.example.reservations;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class ReservationsApplication {
    public static void main(String[] args) {
        SpringApplication.run(ReservationsApplication.class, args);
    }
}
````


### Principal: com.example.reservations.application.port.in

#### `src/main/java/com/example/reservations/application/port/in/ListReservationsUseCase.java`


````java
package com.example.reservations.application.port.in;
public interface ListReservationsUseCase {
    ReservationPage list(ReservationQuery query);
}
````


#### `src/main/java/com/example/reservations/application/port/in/ReservationPage.java`


````java
package com.example.reservations.application.port.in;
import com.example.reservations.domain.model.Reserva;
import java.util.List;
public record ReservationPage(List<Reserva> items, String siguienteCursor) {
    public ReservationPage { items = List.copyOf(items); }
}
````


#### `src/main/java/com/example/reservations/application/port/in/ReservationQuery.java`


````java
package com.example.reservations.application.port.in;
import com.example.reservations.domain.model.Reserva;
public record ReservationQuery(Long usuarioId, Reserva.Estado estado, int limite, String cursor) {
    public ReservationQuery {
        if (usuarioId != null && usuarioId <= 0) throw new IllegalArgumentException("Usuario inválido");
        if (limite < 1 || limite > 100) throw new IllegalArgumentException("Límite inválido");
        if (cursor != null && (cursor.isBlank() || cursor.length() > 2048))
            throw new IllegalArgumentException("Cursor inválido");
    }
}
````


#### `src/main/java/com/example/reservations/application/port/in/ReservationUseCases.java`


````java
package com.example.reservations.application.port.in;
import com.example.reservations.domain.model.*;
public interface ReservationUseCases {
    Reserva create(DatosReserva datos, String idempotencyKey);
    Reserva find(Long id);
    Reserva modify(Long id, long expectedVersion, DatosReserva datos);
    Reserva cancel(Long id, long expectedVersion);
}
````


### Principal: com.example.reservations.application.port.out

#### `src/main/java/com/example/reservations/application/port/out/AirportCatalog.java`


````java
package com.example.reservations.application.port.out;
public interface AirportCatalog { boolean exists(String airportCode); }
````


#### `src/main/java/com/example/reservations/application/port/out/BookingCatalog.java`


````java
package com.example.reservations.application.port.out;
import com.example.reservations.domain.model.*;
import java.util.*;
/** Lee referencias existentes; reservar no crea ni sobrescribe datos maestros compartidos. */
public interface BookingCatalog {
    Optional<Usuario> findUsuario(Long id);
    Optional<Itinerario> findItinerario(Long id);
    List<Pasajero> findPasajeros(Set<Long> ids);
}
````


#### `src/main/java/com/example/reservations/application/port/out/NotificationGateway.java`


````java
package com.example.reservations.application.port.out;
import com.example.reservations.domain.model.ReservationEvent;
/** Punto de extensión para el futuro worker outbox. */
public interface NotificationGateway { void notify(ReservationEvent event); }
````


#### `src/main/java/com/example/reservations/application/port/out/ReservationQueryPort.java`


````java
package com.example.reservations.application.port.out;
import com.example.reservations.domain.model.Reserva;
import java.util.List;
public interface ReservationQueryPort {
    /** Orden ascendente por identificador, sin offset ni tipos Spring Data en el puerto. */
    List<Reserva> findAfter(Long usuarioId, Reserva.Estado estado, long afterId, int maxResults);
}
````


#### `src/main/java/com/example/reservations/application/port/out/ReservationStore.java`


````java
package com.example.reservations.application.port.out;
import com.example.reservations.domain.model.*;
import java.util.Optional;
public interface ReservationStore {
    Optional<Reserva> findById(Long id);
    /**
     * Transacción atómica reserva + outbox. expectedVersion=-1 inserta, el resto compara versión.
     * Devuelve ID generado y versión persistida. Claves repetidas producen DuplicateReservationException.
     * Nunca realiza llamadas al notificador.
     */
    Reserva saveWithEvent(Reserva reservation, long expectedVersion, ReservationEvent event);
}
````


### Principal: com.example.reservations.application.service

#### `src/main/java/com/example/reservations/application/service/ListReservationsService.java`


````java
package com.example.reservations.application.service;
import com.example.reservations.application.port.in.*;
import com.example.reservations.application.port.out.ReservationQueryPort;
import com.example.reservations.domain.model.Reserva;
import java.util.*;
public final class ListReservationsService implements ListReservationsUseCase {
    private final ReservationQueryPort queryPort;
    public ListReservationsService(ReservationQueryPort queryPort) { this.queryPort = Objects.requireNonNull(queryPort); }
    @Override public ReservationPage list(ReservationQuery query) {
        Objects.requireNonNull(query);
        long after = ReservationCursor.decode(query);
        List<Reserva> fetched = queryPort.findAfter(query.usuarioId(), query.estado(), after, query.limite() + 1);
        boolean hasMore = fetched.size() > query.limite();
        List<Reserva> items = fetched.subList(0, Math.min(fetched.size(), query.limite()));
        String next = hasMore ? ReservationCursor.encode(items.getLast().id(), query) : null;
        return new ReservationPage(items, next);
    }
}
````


#### `src/main/java/com/example/reservations/application/service/ReservationCursor.java`


````java
package com.example.reservations.application.service;
import com.example.reservations.application.port.in.ReservationQuery;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
/** Cursor de navegación, no una credencial ni un mecanismo de autorización. */
final class ReservationCursor {
    private ReservationCursor() {}
    static String encode(long afterId, ReservationQuery query) {
        String payload = "v1|" + afterId + "|" + filters(query);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    }
    static long decode(ReservationQuery query) {
        if (query.cursor() == null) return 0;
        try {
            String text = new String(Base64.getUrlDecoder().decode(query.cursor()), StandardCharsets.UTF_8);
            String[] parts = text.split("\\|", -1);
            if (parts.length != 5 || !parts[0].equals("v1")) throw new IllegalArgumentException();
            long after = Long.parseLong(parts[1]);
            if (after <= 0 || !encode(after, query).equals(query.cursor())) throw new IllegalArgumentException();
            return after;
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Cursor inválido o incompatible con los filtros");
        }
    }
    private static String filters(ReservationQuery query) {
        return (query.usuarioId() == null ? "-" : query.usuarioId()) + "|"
                + (query.estado() == null ? "-" : query.estado().name()) + "|" + query.limite();
    }
}
````


#### `src/main/java/com/example/reservations/application/service/ReservationService.java`


````java
package com.example.reservations.application.service;
import com.example.reservations.domain.model.*;
import com.example.reservations.application.port.in.ReservationUseCases;
import com.example.reservations.application.port.out.*;
import com.example.reservations.domain.exception.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
public final class ReservationService implements ReservationUseCases {
    private final ReservationStore store;
    private final BookingCatalog catalog;
    private final AirportCatalog airports;
    private final Clock clock;
    public ReservationService(ReservationStore store, BookingCatalog catalog, AirportCatalog airports, Clock clock) {
        this.store = Objects.requireNonNull(store);
        this.catalog = Objects.requireNonNull(catalog);
        this.airports = Objects.requireNonNull(airports);
        this.clock = Objects.requireNonNull(clock);
    }
    @Override public Reserva create(DatosReserva datos, String idempotencyKey) {
        Reserva nueva = resolve(datos, idempotencyKey);
        return persist(nueva, -1, ReservationEvent.Type.CREATED);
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
        return store.saveWithEvent(reserva, expectedVersion,
                new ReservationEvent(UUID.randomUUID(), type, reserva, clock.instant()));
    }
}
````


### Principal: com.example.reservations.domain.exception

#### `src/main/java/com/example/reservations/domain/exception/DomainException.java`


````java
package com.example.reservations.domain.exception;
public class DomainException extends IllegalArgumentException {
    public DomainException(String message) { super(message); }
}
````


#### `src/main/java/com/example/reservations/domain/exception/DuplicateReservationException.java`


````java
package com.example.reservations.domain.exception;
public class DuplicateReservationException extends RuntimeException {
    public DuplicateReservationException() { super("La clave de idempotencia ya pertenece a una reserva"); }
}
````


#### `src/main/java/com/example/reservations/domain/exception/PersistenceException.java`


````java
package com.example.reservations.domain.exception;
public class PersistenceException extends RuntimeException {
    public PersistenceException(Throwable cause) { super("No se pudo completar la operación de persistencia", cause); }
}
````


#### `src/main/java/com/example/reservations/domain/exception/ReferenceNotFoundException.java`


````java
package com.example.reservations.domain.exception;
public class ReferenceNotFoundException extends RuntimeException {
    private final String resourceType;
    public ReferenceNotFoundException(String type, Object id) {
        super("Referencia inexistente: " + type + " " + id);
        resourceType = type;
    }
    public String resourceType() { return resourceType; }
}
````


#### `src/main/java/com/example/reservations/domain/exception/ReservationNotFoundException.java`


````java
package com.example.reservations.domain.exception;
public class ReservationNotFoundException extends RuntimeException {
    public ReservationNotFoundException(Long id) { super("Reserva no encontrada: " + id); }
}
````


#### `src/main/java/com/example/reservations/domain/exception/ReservationNotModifiableException.java`


````java
package com.example.reservations.domain.exception;
public class ReservationNotModifiableException extends IllegalStateException {
    public ReservationNotModifiableException() { super("Reserva cancelada"); }
}
````


#### `src/main/java/com/example/reservations/domain/exception/UnknownAirportException.java`


````java
package com.example.reservations.domain.exception;
public class UnknownAirportException extends RuntimeException {
    public UnknownAirportException(String code) { super("Aeropuerto inexistente: " + code); }
}
````


#### `src/main/java/com/example/reservations/domain/exception/VersionConflictException.java`


````java
package com.example.reservations.domain.exception;
public class VersionConflictException extends RuntimeException {
    public VersionConflictException() { super("La reserva fue modificada por otra operación"); }
}
````


### Principal: com.example.reservations.domain.model

#### `src/main/java/com/example/reservations/domain/model/DatosReserva.java`


````java
package com.example.reservations.domain.model;
import java.util.*;
/** Comando de aplicación; no es un DTO de exposición REST. */
public record DatosReserva(Long usuarioId, Long itinerarioId, Set<Long> pasajeroIds) {
    public DatosReserva {
        Reglas.id(usuarioId);
        Reglas.id(itinerarioId);
        pasajeroIds = Set.copyOf(Objects.requireNonNull(pasajeroIds, "pasajeroIds"));
        if (pasajeroIds.isEmpty()) throw new com.example.reservations.domain.exception.DomainException("Reserva sin pasajeros");
        pasajeroIds.forEach(Reglas::id);
    }
}
````


#### `src/main/java/com/example/reservations/domain/model/Itinerario.java`


````java
package com.example.reservations.domain.model;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
public record Itinerario(Long id, BigDecimal precio, String moneda, List<ItinerarioSegmento> segmentos) {
    public Itinerario {
        Reglas.id(id);
        precio = Objects.requireNonNull(precio, "precio").setScale(2, RoundingMode.UNNECESSARY);
        if (precio.signum() < 0 || precio.precision() > 12) throw new com.example.reservations.domain.exception.DomainException("Precio fuera de NUMERIC(12,2)");
        if (!Objects.requireNonNull(moneda, "moneda").matches("[A-Z]{3}"))
            throw new com.example.reservations.domain.exception.DomainException("Moneda debe tener tres letras mayúsculas");
        segmentos = List.copyOf(Objects.requireNonNull(segmentos, "segmentos")).stream()
                .sorted(Comparator.comparingInt(ItinerarioSegmento::orden)).toList();
        if (segmentos.isEmpty()) throw new com.example.reservations.domain.exception.DomainException("Itinerario sin segmentos");
        Set<Long> ids = new HashSet<>();
        Set<Integer> ordenes = new HashSet<>();
        for (ItinerarioSegmento tramo : segmentos) {
            if (!ids.add(tramo.segmento().id()) || !ordenes.add(tramo.orden()))
                throw new com.example.reservations.domain.exception.DomainException("Segmento u orden duplicado");
        }
    }
}
````


#### `src/main/java/com/example/reservations/domain/model/ItinerarioSegmento.java`


````java
package com.example.reservations.domain.model;
import java.util.Objects;
public record ItinerarioSegmento(Segmento segmento, int orden) {
    public ItinerarioSegmento {
        Objects.requireNonNull(segmento, "segmento");
        if (orden <= 0) throw new com.example.reservations.domain.exception.DomainException("Orden debe ser positivo");
    }
}
````


#### `src/main/java/com/example/reservations/domain/model/Pasajero.java`


````java
package com.example.reservations.domain.model;
import java.time.LocalDate;
import java.util.Objects;
public record Pasajero(Long id, String nombre, String apellido, LocalDate fechaNacimiento) {
    public Pasajero {
        Reglas.id(id);
        Reglas.texto(nombre, 100);
        Reglas.texto(apellido, 100);
        Objects.requireNonNull(fechaNacimiento, "fechaNacimiento");
    }
}
````


#### `src/main/java/com/example/reservations/domain/model/Reglas.java`


````java
package com.example.reservations.domain.model;
import java.util.Objects;
final class Reglas {
    private Reglas() {}
    static Long id(Long id) {
        if (Objects.requireNonNull(id, "id") <= 0) throw new com.example.reservations.domain.exception.DomainException("El identificador debe ser positivo");
        return id;
    }
    static String texto(String valor, int max) {
        Objects.requireNonNull(valor, "texto");
        if (valor.isBlank() || valor.length() > max) throw new com.example.reservations.domain.exception.DomainException("Texto vacío o demasiado largo");
        return valor;
    }
}
````


#### `src/main/java/com/example/reservations/domain/model/Reserva.java`


````java
package com.example.reservations.domain.model;
import java.util.*;
public record Reserva(Long id, Usuario usuario, Itinerario itinerario, List<Pasajero> pasajeros,
                      String idempotencyKey, Estado estado, long version) {
    public enum Estado { ACTIVA, CANCELADA }
    public Reserva {
        if (id != null) Reglas.id(id);
        Objects.requireNonNull(usuario, "usuario");
        Objects.requireNonNull(itinerario, "itinerario");
        pasajeros = List.copyOf(Objects.requireNonNull(pasajeros, "pasajeros")).stream()
                .sorted(Comparator.comparing(Pasajero::id)).toList();
        if (pasajeros.isEmpty() || pasajeros.stream().map(Pasajero::id).distinct().count() != pasajeros.size())
            throw new com.example.reservations.domain.exception.DomainException("Pasajeros vacíos o duplicados");
        Reglas.texto(idempotencyKey, 100);
        Objects.requireNonNull(estado, "estado");
        if (version < 0 || (id == null && (version != 0 || estado != Estado.ACTIVA)))
            throw new com.example.reservations.domain.exception.DomainException("Estado o versión inválidos");
    }
    public static Reserva crear(Usuario usuario, Itinerario itinerario, List<Pasajero> pasajeros, String key) {
        return new Reserva(null, usuario, itinerario, pasajeros, key, Estado.ACTIVA, 0);
    }
    public Reserva modificar(Usuario usuario, Itinerario itinerario, List<Pasajero> pasajeros) {
        if (estado == Estado.CANCELADA) throw new com.example.reservations.domain.exception.ReservationNotModifiableException();
        Reserva datos = new Reserva(id, usuario, itinerario, pasajeros, idempotencyKey, estado, version);
        if (equals(datos)) return this;
        return new Reserva(id, usuario, itinerario, pasajeros, idempotencyKey, estado, Math.incrementExact(version));
    }
    public Reserva cancelar() {
        if (estado == Estado.CANCELADA) return this;
        return new Reserva(id, usuario, itinerario, pasajeros, idempotencyKey, Estado.CANCELADA, Math.incrementExact(version));
    }
}
````


#### `src/main/java/com/example/reservations/domain/model/ReservationEvent.java`


````java
package com.example.reservations.domain.model;
import java.time.Instant;
import java.util.*;
public record ReservationEvent(UUID eventId, Type type, Reserva reservation, Instant occurredAt) {
    public enum Type { CREATED, MODIFIED, CANCELLED }
    public ReservationEvent {
        Objects.requireNonNull(eventId);
        Objects.requireNonNull(type);
        Objects.requireNonNull(reservation);
        Objects.requireNonNull(occurredAt);
    }
    public ReservationEvent withReservation(Reserva persisted) {
        return new ReservationEvent(eventId, type, persisted, occurredAt);
    }
}
````


#### `src/main/java/com/example/reservations/domain/model/Segmento.java`


````java
package com.example.reservations.domain.model;
import java.time.LocalDateTime;
import java.util.Objects;
/** fecha representa UTC sin zona para respetar TIMESTAMP del DDL adjunto. */
public record Segmento(Long id, String origen, String destino, String aerolinea, LocalDateTime fecha) {
    public Segmento {
        Reglas.id(id);
        Reglas.texto(origen, 10);
        Reglas.texto(destino, 10);
        Reglas.texto(aerolinea, 100);
        Objects.requireNonNull(fecha, "fecha");
        if (origen.equals(destino)) throw new com.example.reservations.domain.exception.DomainException("Origen y destino deben ser distintos");
    }
}
````


#### `src/main/java/com/example/reservations/domain/model/Usuario.java`


````java
package com.example.reservations.domain.model;
public record Usuario(Long id) { public Usuario { Reglas.id(id); } }
````


### Principal: com.example.reservations.infrastructure.adapter.in.rest

#### `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ActualizarReservaRequest.java`


````java
package com.example.reservations.infrastructure.adapter.in.rest;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.UniqueElements;
import java.util.List;
@Schema(name = "ActualizarReservaRequest", additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record ActualizarReservaRequest(
        @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String itinerarioId,
        @io.swagger.v3.oas.annotations.media.ArraySchema(minItems = 1, uniqueItems = true,
                schema = @Schema(type = "string", minLength = 1, maxLength = 128, pattern = "^[A-Za-z0-9_-]+$"))
        @NotEmpty @UniqueElements List<@NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String> pasajeroIds) {}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ApiProblem.java`


````java
package com.example.reservations.infrastructure.adapter.in.rest;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.util.List;
/** Esquema de documentación de ProblemDetail y sus extensiones; el runtime usa ProblemDetail. */
@Schema(name = "ErrorResponse", requiredProperties = {"type", "title", "status", "detail", "instance", "codigo"})
public record ApiProblem(URI type, String title, @Schema(minimum = "400", maximum = "599") int status,
                         String detail, URI instance, String codigo, List<DetalleError> detalles) {
    @Schema(name = "DetalleError", requiredProperties = {"campo", "mensaje"})
    public record DetalleError(String campo, String mensaje) {}
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/CrearReservaRequest.java`


````java
package com.example.reservations.infrastructure.adapter.in.rest;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.UniqueElements;
import java.util.List;
@Schema(name = "CrearReservaRequest", additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record CrearReservaRequest(
        @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String usuarioId,
        @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String itinerarioId,
        @io.swagger.v3.oas.annotations.media.ArraySchema(minItems = 1, uniqueItems = true,
                schema = @Schema(type = "string", minLength = 1, maxLength = 128, pattern = "^[A-Za-z0-9_-]+$"))
        @NotEmpty @UniqueElements List<@NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String> pasajeroIds) {}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/EstadoReserva.java`


````java
package com.example.reservations.infrastructure.adapter.in.rest;
import io.swagger.v3.oas.annotations.media.Schema;
@Schema(name = "EstadoReserva", enumAsRef = true)
public enum EstadoReserva { ACTIVA, CANCELADA }
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/package-info.java`


````java
/**
 * Adaptador HTTP: DTOs, validación, mappers, ETag/If-Match y ProblemDetail.
 * Los controllers dependen exclusivamente de los puertos de entrada para ejecutar operaciones.
 * Springdoc genera OpenAPI y Swagger UI; no hay lógica de persistencia ni envío de notificaciones aquí.
 */
package com.example.reservations.infrastructure.adapter.in.rest;
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/PaginaReservasResponse.java`


````java
package com.example.reservations.infrastructure.adapter.in.rest;
import io.swagger.v3.oas.annotations.media.*;
import java.util.List;
@Schema(name = "PaginaReservasResponse", requiredProperties = {"items", "siguienteCursor"})
public record PaginaReservasResponse(
        @ArraySchema(maxItems = 100) List<ReservaResponse> items,
        @Schema(nullable = true, minLength = 1, maxLength = 2048, description = "Cursor opaco; null al terminar.") String siguienteCursor) {}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservaResponse.java`


````java
package com.example.reservations.infrastructure.adapter.in.rest;
import io.swagger.v3.oas.annotations.media.*;
import java.time.*;
import java.util.List;
@Schema(name = "ReservaResponse", requiredProperties = {"id", "estado", "revision", "usuario", "itinerario", "pasajeros"})
public record ReservaResponse(
        @Schema(example = "100", minLength = 1, maxLength = 128, pattern = "^[A-Za-z0-9_-]+$") String id,
        EstadoReserva estado,
        @Schema(description = "Revisión informativa; para modificar copiar el header ETag a If-Match.", example = "0") String revision,
        UsuarioResponse usuario, ItinerarioResponse itinerario,
        @ArraySchema(minItems = 1) List<PasajeroResponse> pasajeros) {

    @Schema(name = "UsuarioResponse", requiredProperties = {"id"})
    public record UsuarioResponse(@Schema(example = "10") String id) {}

    @Schema(name = "PasajeroResponse", requiredProperties = {"id", "nombre", "apellido", "fechaNacimiento"})
    public record PasajeroResponse(String id,
            @Schema(minLength = 1, maxLength = 100, example = "Ana") String nombre,
            @Schema(minLength = 1, maxLength = 100, example = "Pérez") String apellido,
            @Schema(type = "string", format = "date", example = "1990-01-01") LocalDate fechaNacimiento) {}

    @Schema(name = "ItinerarioResponse", requiredProperties = {"id", "precio", "segmentos"})
    public record ItinerarioResponse(String id, PrecioResponse precio,
            @ArraySchema(minItems = 1, arraySchema = @Schema(description = "Orden ascendente; id y orden únicos dentro del itinerario."))
            List<SegmentoResponse> segmentos) {}

    @Schema(name = "PrecioResponse", requiredProperties = {"importe", "moneda"},
            description = "Precio del itinerario, no implica un cobro ni multiplicación por pasajeros.")
    public record PrecioResponse(
            @Schema(pattern = "^(0|[1-9][0-9]{0,9})\\.[0-9]{2}$", example = "150.00") String importe,
            @Schema(pattern = "^[A-Z]{3}$", example = "PEN") String moneda) {}

    @Schema(name = "SegmentoResponse", requiredProperties = {"id", "orden", "origen", "destino", "aerolinea", "fechaVuelo"})
    public record SegmentoResponse(String id, @Schema(minimum = "1") int orden,
            @Schema(minLength = 1, maxLength = 10, example = "LIM") String origen,
            @Schema(minLength = 1, maxLength = 10, example = "CUZ") String destino,
            @Schema(minLength = 1, maxLength = 100, example = "LATAM") String aerolinea,
            @Schema(type = "string", format = "date-time", example = "2030-12-01T15:00:00Z") Instant fechaVuelo) {}
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationController.java`


````java
package com.example.reservations.infrastructure.adapter.in.rest;
import com.example.reservations.application.port.in.*;
import com.example.reservations.domain.model.Reserva;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.*;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.net.URI;

@RestController
@RequestMapping(value = "/api/v1/reservas", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Reservas", description = "Creación, consulta, modificación y cancelación de reservas")
public class ReservationController {
    private final ReservationUseCases reservations;
    private final ListReservationsUseCase listing;
    private final ReservationHttpMapper mapper;
    private final ReservationEtags etags;
    public ReservationController(ReservationUseCases reservations, ListReservationsUseCase listing,
                                 ReservationHttpMapper mapper, ReservationEtags etags) {
        this.reservations = reservations; this.listing = listing; this.mapper = mapper; this.etags = etags;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "crearReserva", summary = "Crear una reserva",
            description = "Referencias existentes. Idempotency-Key es global: reutilizar una clave confirmada devuelve 409, incluso con el mismo cuerpo. No se crean maestros. Valida aeropuertos y fechas futuras. Notificación asíncrona.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Reserva creada",
                headers = {@Header(name = "Location", schema = @Schema(type = "string"), description = "URI de la reserva"),
                           @Header(name = "ETag", schema = @Schema(type = "string"), description = "Copiar a If-Match para modificar")},
                content = @Content(schema = @Schema(implementation = ReservaResponse.class))),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/SolicitudInvalida"),
        @ApiResponse(responseCode = "404", ref = "#/components/responses/NoEncontrado"),
        @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflicto"),
        @ApiResponse(responseCode = "default", ref = "#/components/responses/ErrorServicio")})
    public ResponseEntity<ReservaResponse> create(
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) @Pattern(regexp = "^[A-Za-z0-9._:-]+$")
            @Parameter(description = "Clave única de la operación, generada por el cliente.", required = true) String key,
            @Valid @RequestBody CrearReservaRequest request) {
        ReservaResponse response = mapper.toResponse(reservations.create(mapper.toCommand(request), key));
        return ResponseEntity.created(URI.create("/api/v1/reservas/" + response.id()))
                .eTag(etags.of(response)).cacheControl(CacheControl.noStore()).body(response);
    }

    @GetMapping("/{reservaId}")
    @Operation(operationId = "obtenerReserva", summary = "Obtener una reserva",
            description = "Incluye reservas canceladas. Devuelve ETag para modificaciones posteriores.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Reserva vigente",
                headers = @Header(name = "ETag", schema = @Schema(type = "string")),
                content = @Content(schema = @Schema(implementation = ReservaResponse.class))),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/SolicitudInvalida"),
        @ApiResponse(responseCode = "404", ref = "#/components/responses/NoEncontrado"),
        @ApiResponse(responseCode = "default", ref = "#/components/responses/ErrorServicio")})
    public ResponseEntity<ReservaResponse> get(
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String reservaId) {
        return ok(reservations.find(mapper.id(reservaId)));
    }

    @GetMapping
    @Operation(operationId = "listarReservas", summary = "Listar reservas con cursor",
            description = "Filtros AND; incluye canceladas si no se filtra estado. Orden estable de alta ascendente. Cursores ligados a filtros y límite, sin instantánea entre páginas. Cursor inválido/incompatible: 400. Sin coincidencias: 200 con items vacío.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Página de reservas",
                content = @Content(schema = @Schema(implementation = PaginaReservasResponse.class))),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/SolicitudInvalida"),
        @ApiResponse(responseCode = "default", ref = "#/components/responses/ErrorServicio")})
    public PaginaReservasResponse list(
            @RequestParam(required = false) @Size(min = 1, max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String usuarioId,
            @RequestParam(required = false) EstadoReserva estado,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limite,
            @RequestParam(required = false) @Size(min = 1, max = 2048) String cursor) {
        return mapper.toResponse(listing.list(new ReservationQuery(usuarioId == null ? null : mapper.id(usuarioId),
                estado == null ? null : Reserva.Estado.valueOf(estado.name()), limite, cursor)));
    }

    @PutMapping(value = "/{reservaId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "actualizarReserva", summary = "Reemplazar los datos editables",
            description = "Reemplaza itinerario y pasajeros; propietario inmutable. If-Match debe ser el ETag fuerte completo de la lectura previa. No se aceptan listas, comodín ni tags débiles. Falta/formato inválido: 400; desactualizado: 409 por decisión contractual. Una cancelada no admite cambios. Sin cambios devuelve misma revisión; no genera evento adicional.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Reserva actualizada",
                headers = @Header(name = "ETag", schema = @Schema(type = "string")),
                content = @Content(schema = @Schema(implementation = ReservaResponse.class))),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/SolicitudInvalida"),
        @ApiResponse(responseCode = "404", ref = "#/components/responses/NoEncontrado"),
        @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflicto"),
        @ApiResponse(responseCode = "default", ref = "#/components/responses/ErrorServicio")})
    public ResponseEntity<ReservaResponse> modify(
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String reservaId,
            @RequestHeader("If-Match") @Size(max = 128) @Pattern(regexp = ReservationEtags.PATTERN) String ifMatch,
            @Valid @RequestBody ActualizarReservaRequest request) {
        long id = mapper.id(reservaId);
        // Convertir y validar también los IDs antes de invocar un puerto.
        Datos validated = new Datos(mapper.id(request.itinerarioId()),
                request.pasajeroIds().stream().map(mapper::id).collect(java.util.stream.Collectors.toSet()));
        Reserva current = reservations.find(id);
        etags.requireMatch(ifMatch, mapper.toResponse(current));
        return ok(reservations.modify(id, current.version(),
                new com.example.reservations.domain.model.DatosReserva(current.usuario().id(), validated.itinerary(), validated.passengers())));
    }

    @DeleteMapping("/{reservaId}")
    @Operation(operationId = "cancelarReserva", summary = "Cancelar una reserva",
            description = "Cancelación lógica, sin cuerpo. Exige If-Match fuerte vigente; ausencia/formato inválido: 400; desactualizado: 409. Repetir con ETag vigente devuelve 200 sin nuevo evento. Conserva el recurso para GET.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Reserva cancelada",
                headers = @Header(name = "ETag", schema = @Schema(type = "string")),
                content = @Content(schema = @Schema(implementation = ReservaResponse.class))),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/SolicitudInvalida"),
        @ApiResponse(responseCode = "404", ref = "#/components/responses/NoEncontrado"),
        @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflicto"),
        @ApiResponse(responseCode = "default", ref = "#/components/responses/ErrorServicio")})
    public ResponseEntity<ReservaResponse> cancel(
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String reservaId,
            @RequestHeader("If-Match") @Size(max = 128) @Pattern(regexp = ReservationEtags.PATTERN) String ifMatch) {
        Reserva current = reservations.find(mapper.id(reservaId));
        etags.requireMatch(ifMatch, mapper.toResponse(current));
        return ok(reservations.cancel(current.id(), current.version()));
    }

    private ResponseEntity<ReservaResponse> ok(Reserva reserva) {
        ReservaResponse response = mapper.toResponse(reserva);
        return ResponseEntity.ok().eTag(etags.of(response)).cacheControl(CacheControl.noStore()).body(response);
    }
    private record Datos(long itinerary, java.util.Set<Long> passengers) {}
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationEtags.java`


````java
package com.example.reservations.infrastructure.adapter.in.rest;
import com.example.reservations.domain.exception.VersionConflictException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import java.security.*;
import java.util.HexFormat;
@Component
public class ReservationEtags {
    public static final String PATTERN = "^\"[0-9]+-[a-f0-9]{64}\"$";
    private final ObjectMapper json;
    public ReservationEtags(ObjectMapper json) { this.json = json; }
    public String of(ReservaResponse response) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(response));
            return "\"" + response.revision() + "-" + HexFormat.of().formatHex(hash) + "\"";
        } catch (NoSuchAlgorithmException | JsonProcessingException ex) {
            throw new IllegalStateException("No se pudo generar el ETag", ex);
        }
    }
    public void requireMatch(String header, ReservaResponse current) {
        if (header == null || !header.matches(PATTERN)) throw new IllegalArgumentException("If-Match inválido");
        if (!of(current).equals(header)) throw new VersionConflictException();
    }
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationExceptionHandler.java`


````java
package com.example.reservations.infrastructure.adapter.in.rest;
import com.example.reservations.domain.exception.*;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.*;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import java.net.URI;
import java.util.List;
@RestControllerAdvice
public class ReservationExceptionHandler extends ResponseEntityExceptionHandler {
    @ExceptionHandler({IllegalArgumentException.class, UnknownAirportException.class})
    ResponseEntity<Object> invalid(Exception ex, WebRequest request) {
        return problem(400, "SOLICITUD_INVALIDA", "La solicitud contiene datos inválidos.", null, request, new HttpHeaders());
    }
    @ExceptionHandler(ReservationNotFoundException.class)
    ResponseEntity<Object> notFound(ReservationNotFoundException ex, WebRequest request) {
        return problem(404, "RECURSO_NO_ENCONTRADO", "No se encontró la reserva.", null, request, new HttpHeaders());
    }
    @ExceptionHandler(ReferenceNotFoundException.class)
    ResponseEntity<Object> reference(ReferenceNotFoundException ex, WebRequest request) {
        boolean user = "usuario".equals(ex.resourceType());
        return problem(user ? 400 : 404, user ? "USUARIO_INVALIDO" : "RECURSO_NO_ENCONTRADO",
                user ? "El usuario indicado no es válido." : "No se encontró una referencia de la reserva.",
                null, request, new HttpHeaders());
    }
    @ExceptionHandler(VersionConflictException.class)
    ResponseEntity<Object> stale(VersionConflictException ex, WebRequest request) {
        return problem(409, "REVISION_DESACTUALIZADA", "La reserva cambió; consulta su ETag vigente.",
                null, request, new HttpHeaders());
    }
    @ExceptionHandler(DuplicateReservationException.class)
    ResponseEntity<Object> duplicate(DuplicateReservationException ex, WebRequest request) {
        return problem(409, "CLAVE_IDEMPOTENCIA_UTILIZADA", "La clave de idempotencia ya fue utilizada.",
                null, request, new HttpHeaders());
    }
    @ExceptionHandler(ReservationNotModifiableException.class)
    ResponseEntity<Object> cancelled(ReservationNotModifiableException ex, WebRequest request) {
        return problem(409, "RESERVA_CANCELADA", "No se puede modificar una reserva cancelada.",
                null, request, new HttpHeaders());
    }
    @ExceptionHandler(PersistenceException.class)
    ResponseEntity<Object> unavailable(PersistenceException ex, WebRequest request) {
        return problem(503, "SERVICIO_NO_DISPONIBLE", "No se pudo completar la operación en este momento.",
                null, request, new HttpHeaders());
    }
    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> unexpected(Exception ex, WebRequest request) {
        logger.error("Error no previsto al procesar la reserva", ex);
        return problem(500, "ERROR_INTERNO", "No se pudo completar la operación.",
                null, request, new HttpHeaders());
    }
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode status, WebRequest request) {
        List<ApiProblem.DetalleError> details = null;
        if (ex instanceof MethodArgumentNotValidException invalid) {
            details = invalid.getBindingResult().getFieldErrors().stream()
                    .map(e -> new ApiProblem.DetalleError(e.getField(), "Valor inválido")).distinct().limit(20).toList();
        }
        String code = status.value() == 404 ? "RECURSO_NO_ENCONTRADO" : "SOLICITUD_INVALIDA";
        String message = status.value() == 404 ? "No se encontró el recurso." : "La solicitud no es válida para esta operación.";
        if (status.is5xxServerError()) { code = "ERROR_INTERNO"; message = "No se pudo completar la operación."; }
        return problem(status.value(), code, message, details, request, headers);
    }
    private ResponseEntity<Object> problem(int status, String code, String detail,
                                            List<ApiProblem.DetalleError> details, WebRequest request, HttpHeaders source) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(status), detail);
        problem.setType(URI.create("urn:reservations:problem:" + code.toLowerCase(java.util.Locale.ROOT).replace('_', '-')));
        problem.setTitle(HttpStatus.valueOf(status).getReasonPhrase());
        if (request instanceof ServletWebRequest servlet) {
            problem.setInstance(URI.create(servlet.getRequest().getRequestURI()));
        }
        problem.setProperty("codigo", code);
        if (details != null && !details.isEmpty()) problem.setProperty("detalles", details);
        HttpHeaders headers = new HttpHeaders(source);
        headers.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        headers.setCacheControl(CacheControl.noStore());
        return new ResponseEntity<>(problem, headers, status);
    }
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationHttpMapper.java`


````java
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
````


### Principal: com.example.reservations.infrastructure.adapter.out.airport

#### `src/main/java/com/example/reservations/infrastructure/adapter/out/airport/ConfiguredAirportCatalog.java`


````java
package com.example.reservations.infrastructure.adapter.out.airport;
import com.example.reservations.application.port.out.AirportCatalog;
import java.util.Set;
/** Catálogo explícito para desarrollo; vacío rechaza todo, no inventa aeropuertos. */
public final class ConfiguredAirportCatalog implements AirportCatalog {
    private final Set<String> codes;
    public ConfiguredAirportCatalog(Set<String> codes) { this.codes = Set.copyOf(codes); }
    @Override public boolean exists(String airportCode) { return codes.contains(airportCode); }
}
````


### Principal: com.example.reservations.infrastructure.adapter.out.notification

#### `src/main/java/com/example/reservations/infrastructure/adapter/out/notification/package-info.java`


````java
/** Worker de entrega pendiente; la persistencia ya registra eventos en outbox. */
package com.example.reservations.infrastructure.adapter.out.notification;
````


### Principal: com.example.reservations.infrastructure.adapter.out.persistence

#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/BookingCatalogPersistenceAdapter.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import com.example.reservations.application.port.out.BookingCatalog;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
@Component
@Transactional(readOnly = true)
public class BookingCatalogPersistenceAdapter implements BookingCatalog {
    private final UsuarioRepository usuarios;
    private final ItinerarioRepository itinerarios;
    private final PasajeroRepository pasajeros;
    private final PersistenceMapper mapper;
    public BookingCatalogPersistenceAdapter(UsuarioRepository usuarios, ItinerarioRepository itinerarios,
                                             PasajeroRepository pasajeros, PersistenceMapper mapper) {
        this.usuarios = usuarios; this.itinerarios = itinerarios; this.pasajeros = pasajeros; this.mapper = mapper;
    }
    @Override public Optional<Usuario> findUsuario(Long id) { return usuarios.findById(id).map(mapper::toDomain); }
    @Override public Optional<Itinerario> findItinerario(Long id) {
        return itinerarios.findWithSegmentosById(id).map(mapper::toDomain);
    }
    @Override public List<Pasajero> findPasajeros(Set<Long> ids) {
        return pasajeros.findAllById(ids).stream().map(mapper::toDomain).toList();
    }
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ItinerarioJpa.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.*;
@Entity @Table(name = "itinerario")
public class ItinerarioJpa {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(nullable = false, precision = 12, scale = 2) BigDecimal precio;
    @Column(nullable = false, length = 3) String moneda;
    @OneToMany(mappedBy = "itinerario", fetch = FetchType.LAZY)
    @OrderBy("orden ASC")
    List<ItinerarioSegmentoJpa> segmentos = new ArrayList<>();
    protected ItinerarioJpa() {}
    public Long getId() { return id; }
    public BigDecimal getPrecio() { return precio; }
    public String getMoneda() { return moneda; }
    public List<ItinerarioSegmentoJpa> getSegmentos() { return segmentos; }
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ItinerarioRepository.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import org.springframework.data.jpa.repository.JpaRepository;
interface ItinerarioRepository extends JpaRepository<ItinerarioJpa, Long> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"segmentos", "segmentos.segmento"})
    java.util.Optional<ItinerarioJpa> findWithSegmentosById(Long id);
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ItinerarioSegmentoId.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
import java.io.Serializable;
import java.util.Objects;
@Embeddable
public class ItinerarioSegmentoId implements Serializable {
    @Column(name = "itinerario_id") Long itinerarioId;
    @Column(name = "segmento_id") Long segmentoId;
    protected ItinerarioSegmentoId() {}
    public ItinerarioSegmentoId(Long itinerarioId, Long segmentoId) {
        this.itinerarioId = itinerarioId;
        this.segmentoId = segmentoId;
    }
    @Override public boolean equals(Object other) {
        return this == other || other instanceof ItinerarioSegmentoId id
                && Objects.equals(itinerarioId, id.itinerarioId) && Objects.equals(segmentoId, id.segmentoId);
    }
    @Override public int hashCode() { return Objects.hash(itinerarioId, segmentoId); }
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ItinerarioSegmentoJpa.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
@Entity @Table(name = "itinerario_segmento",
        uniqueConstraints = @UniqueConstraint(name = "uq_itinerario_orden", columnNames = {"itinerario_id", "orden"}))
public class ItinerarioSegmentoJpa {
    @EmbeddedId ItinerarioSegmentoId id;
    @MapsId("itinerarioId") @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "itinerario_id", nullable = false) ItinerarioJpa itinerario;
    @MapsId("segmentoId") @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "segmento_id", nullable = false) SegmentoJpa segmento;
    @Column(nullable = false) int orden;
    protected ItinerarioSegmentoJpa() {}
    public SegmentoJpa getSegmento() { return segmento; }
    public int getOrden() { return orden; }
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/OutboxJpa.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.UUID;
@Entity @Table(name = "reservation_outbox",
        uniqueConstraints = @UniqueConstraint(name = "uq_outbox_reserva_version", columnNames = {"reserva_id", "reserva_version"}))
public class OutboxJpa {
    @Id UUID id;
    @Column(name = "reserva_id", nullable = false) Long reservaId;
    @Column(name = "reserva_version", nullable = false) long reservaVersion;
    @Column(nullable = false, length = 16) String tipo;
    @JdbcTypeCode(SqlTypes.JSON) @Column(nullable = false, columnDefinition = "jsonb") String payload;
    @Column(name = "occurred_at", nullable = false) Instant occurredAt;
    @Column(name = "published_at") Instant publishedAt;
    protected OutboxJpa() {}
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/PasajeroJpa.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
import java.time.LocalDate;
@Entity @Table(name = "pasajero")
public class PasajeroJpa {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    @Column(nullable = false, length = 100) String nombre;
    @Column(nullable = false, length = 100) String apellido;
    @Column(name = "fecha_nacimiento", nullable = false) LocalDate fechaNacimiento;
    protected PasajeroJpa() {}
    public Long getId() { return id; }
    public String getNombre() { return nombre; }
    public String getApellido() { return apellido; }
    public LocalDate getFechaNacimiento() { return fechaNacimiento; }
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/PasajeroRepository.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import org.springframework.data.jpa.repository.JpaRepository;
interface PasajeroRepository extends JpaRepository<PasajeroJpa, Long> {
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/PersistenceMapper.java`


````java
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
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ReservaJpa.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
import java.util.*;
@Entity @Table(name = "reserva",
        uniqueConstraints = @UniqueConstraint(name = "uq_reserva_idempotency", columnNames = "idempotency_key"))
public class ReservaJpa {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usuario_id", nullable = false) UsuarioJpa usuario;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "itinerario_id", nullable = false) ItinerarioJpa itinerario;
    // Sin cascadas: los pasajeros pertenecen al maestro y pueden estar en varias reservas.
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "reserva_pasajero", joinColumns = @JoinColumn(name = "reserva_id"),
            inverseJoinColumns = @JoinColumn(name = "pasajero_id"))
    Set<PasajeroJpa> pasajeros = new HashSet<>();
    @Column(name = "idempotency_key", nullable = false, length = 100, updatable = false) String idempotencyKey;
    @Column(nullable = false, length = 16) String estado;
    @Version @Column(nullable = false) Long version;
    protected ReservaJpa() {}
    public Long getId() { return id; }
    public UsuarioJpa getUsuario() { return usuario; }
    public ItinerarioJpa getItinerario() { return itinerario; }
    public Set<PasajeroJpa> getPasajeros() { return pasajeros; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getEstado() { return estado; }
    public Long getVersion() { return version; }
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ReservaRepository.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import org.springframework.data.jpa.repository.JpaRepository;
interface ReservaRepository extends JpaRepository<ReservaJpa, Long> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"usuario", "itinerario", "pasajeros"})
    java.util.Optional<ReservaJpa> findDetailedById(Long id);
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"usuario", "itinerario", "pasajeros"})
    java.util.List<ReservaJpa> findAllDetailedByIdIn(java.util.List<Long> ids);
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ReservationPersistenceAdapter.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import com.example.reservations.domain.exception.*;
import com.example.reservations.application.port.out.ReservationStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.util.stream.Collectors;

@Component
public class ReservationPersistenceAdapter implements ReservationStore {
    private final ReservaRepository reservas;
    private final PersistenceMapper mapper;
    private final EntityManager em;
    private final ObjectMapper json;
    private final TransactionTemplate writes;
    private final TransactionTemplate reads;
    public ReservationPersistenceAdapter(ReservaRepository reservas, PersistenceMapper mapper, EntityManager em,
                                         ObjectMapper json, PlatformTransactionManager txManager) {
        this.reservas = reservas; this.mapper = mapper; this.em = em; this.json = json;
        writes = new TransactionTemplate(txManager);
        // El puerto es una unidad de trabajo completa; se captura también el fallo de commit.
        writes.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        reads = new TransactionTemplate(txManager);
        reads.setReadOnly(true);
    }
    @Override public Optional<Reserva> findById(Long id) {
        return reads.execute(status -> reservas.findDetailedById(id).map(mapper::toDomain));
    }
    @Override public Reserva saveWithEvent(Reserva candidate, long expectedVersion, ReservationEvent event) {
        validate(candidate, expectedVersion, event);
        try {
            return writes.execute(status -> write(candidate, expectedVersion, event));
        } catch (OptimisticLockingFailureException | OptimisticLockException ex) {
            throw new VersionConflictException();
        } catch (DataAccessException | jakarta.persistence.PersistenceException ex) {
            if (isIdempotencyConflict(ex)) throw new DuplicateReservationException();
            throw new com.example.reservations.domain.exception.PersistenceException(ex);
        }
    }
    private Reserva write(Reserva candidate, long expectedVersion, ReservationEvent event) {
        UsuarioJpa usuario = em.getReference(UsuarioJpa.class, candidate.usuario().id());
        ItinerarioJpa itinerario = em.getReference(ItinerarioJpa.class, candidate.itinerario().id());
        Set<PasajeroJpa> pasajeros = candidate.pasajeros().stream()
                .map(p -> em.getReference(PasajeroJpa.class, p.id())).collect(Collectors.toSet());
        ReservaJpa entity;
        if (expectedVersion == -1) {
            entity = mapper.newEntity(candidate, usuario, itinerario, pasajeros);
            entity = reservas.saveAndFlush(entity);
        } else {
            entity = reservas.findDetailedById(candidate.id())
                    .orElseThrow(() -> new ReservationNotFoundException(candidate.id()));
            if (entity.getVersion() != expectedVersion) throw new VersionConflictException();
            if (!entity.getIdempotencyKey().equals(candidate.idempotencyKey()))
                throw new IllegalArgumentException("La clave de idempotencia es inmutable");
            mapper.apply(candidate, entity, usuario, itinerario, pasajeros);
            reservas.flush();
        }
        Reserva persisted = mapper.toDomain(entity);
        if (persisted.version() != candidate.version())
            throw new IllegalArgumentException("La operación no representa un cambio de reserva");
        ReservationEvent savedEvent = event.withReservation(persisted);
        OutboxJpa outbox = new OutboxJpa();
        outbox.id = event.eventId(); outbox.reservaId = persisted.id(); outbox.reservaVersion = persisted.version();
        outbox.tipo = event.type().name(); outbox.occurredAt = event.occurredAt();
        try {
            outbox.payload = json.writeValueAsString(savedEvent);
        } catch (JsonProcessingException ex) {
            throw new com.example.reservations.domain.exception.PersistenceException(ex);
        }
        em.persist(outbox);
        em.flush();
        return persisted;
    }
    private void validate(Reserva candidate, long expectedVersion, ReservationEvent event) {
        Objects.requireNonNull(candidate); Objects.requireNonNull(event);
        if (!candidate.equals(event.reservation())) throw new IllegalArgumentException("Evento de otra reserva");
        if (expectedVersion == -1) {
            if (candidate.id() != null || candidate.version() != 0 || event.type() != ReservationEvent.Type.CREATED)
                throw new IllegalArgumentException("Alta inválida");
        } else {
            if (expectedVersion < 0 || candidate.id() == null || candidate.version() != Math.incrementExact(expectedVersion)
                    || event.type() == ReservationEvent.Type.CREATED)
                throw new IllegalArgumentException("Actualización inválida");
            boolean cancelled = candidate.estado() == Reserva.Estado.CANCELADA;
            if (cancelled != (event.type() == ReservationEvent.Type.CANCELLED))
                throw new IllegalArgumentException("Tipo de evento incompatible con el estado");
        }
    }
    private boolean isIdempotencyConflict(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && "uq_reserva_idempotency".equals(violation.getConstraintName())) return true;
        }
        return false;
    }
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ReservationQueryPersistenceAdapter.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.application.port.out.ReservationQueryPort;
import com.example.reservations.domain.model.Reserva;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.Predicate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;
import java.util.*;
@Component
public class ReservationQueryPersistenceAdapter implements ReservationQueryPort {
    private final EntityManager em;
    private final ReservaRepository repository;
    private final PersistenceMapper mapper;
    public ReservationQueryPersistenceAdapter(EntityManager em, ReservaRepository repository, PersistenceMapper mapper) {
        this.em = em; this.repository = repository; this.mapper = mapper;
    }
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Reserva> findAfter(Long usuarioId, Reserva.Estado estado, long afterId, int maxResults) {
        if (afterId < 0 || maxResults < 1 || maxResults > 101) throw new IllegalArgumentException("Paginación inválida");
        var cb = em.getCriteriaBuilder();
        var query = cb.createQuery(Long.class);
        var root = query.from(ReservaJpa.class);
        List<Predicate> predicates = new ArrayList<>();
        predicates.add(cb.greaterThan(root.get("id"), afterId));
        if (usuarioId != null) predicates.add(cb.equal(root.get("usuario").get("id"), usuarioId));
        if (estado != null) predicates.add(cb.equal(root.get("estado"), estado.name()));
        query.select(root.get("id")).where(predicates.toArray(Predicate[]::new)).orderBy(cb.asc(root.get("id")));
        List<Long> ids = em.createQuery(query).setMaxResults(maxResults).getResultList();
        if (ids.isEmpty()) return List.of();
        // La paginación se aplica antes de cargar colecciones; nunca paginar un JOIN FETCH.
        return repository.findAllDetailedByIdIn(ids).stream()
                .sorted(Comparator.comparing(ReservaJpa::getId)).map(mapper::toDomain).toList();
    }
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/SegmentoJpa.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
import java.time.LocalDateTime;
@Entity @Table(name = "segmento")
public class SegmentoJpa {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(nullable = false, length = 10) String origen;
    @Column(nullable = false, length = 10) String destino;
    @Column(nullable = false, length = 100) String aerolinea;
    @Column(nullable = false) LocalDateTime fecha;
    protected SegmentoJpa() {}
    public Long getId() { return id; }
    public String getOrigen() { return origen; }
    public String getDestino() { return destino; }
    public String getAerolinea() { return aerolinea; }
    public LocalDateTime getFecha() { return fecha; }
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/UsuarioJpa.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
@Entity @Table(name = "usuario")
public class UsuarioJpa {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    protected UsuarioJpa() {}
    public Long getId() { return id; }
}
````


#### `src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/UsuarioRepository.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import org.springframework.data.jpa.repository.JpaRepository;
interface UsuarioRepository extends JpaRepository<UsuarioJpa, Long> {
}
````


### Principal: com.example.reservations.infrastructure.config

#### `src/main/java/com/example/reservations/infrastructure/config/OpenApiConfiguration.java`


````java
package com.example.reservations.infrastructure.config;
import com.example.reservations.infrastructure.adapter.in.rest.ApiProblem;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.*;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.*;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.*;
import java.util.List;
@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {
    @Bean OpenAPI reservationOpenApi() {
        Components components = new Components();
        ModelConverters.getInstance().readAll(ApiProblem.class).forEach(components::addSchemas);
        components.addResponses("SolicitudInvalida", error("Datos, parámetros, JSON o cabeceras inválidos; usuario o aeropuerto desconocido. HTTP 400."));
        components.addResponses("NoEncontrado", error("Reserva, itinerario o pasajero inexistente. HTTP 404."));
        components.addResponses("Conflicto", error("CLAVE_IDEMPOTENCIA_UTILIZADA, REVISION_DESACTUALIZADA o RESERVA_CANCELADA. HTTP 409."));
        components.addResponses("ErrorServicio", error("Error de protocolo HTTP, error interno o indisponibilidad. No incluye mensajes internos."));
        return new OpenAPI().openapi("3.0.3")
                .info(new Info().title("API de reservas de vuelos").version("1.1.0")
                        .description("API sin seguridad en esta etapa. DTOs independientes del dominio. Fechas UTC; importes decimales como cadenas. ETag/If-Match para concurrencia. Las notificaciones se registran para entrega asíncrona."))
                .servers(List.of(new Server().url("/api/v1"))).components(components);
    }
    private ApiResponse error(String description) {
        return new ApiResponse().description(description).content(new Content().addMediaType("application/problem+json",
                new MediaType().schema(new Schema<>().$ref("#/components/schemas/ErrorResponse"))));
    }
    @Bean OpenApiCustomizer relativeReservationPaths() {
        return api -> {
            Paths paths = new Paths();
            api.getPaths().forEach((path, item) -> paths.addPathItem(
                    path.startsWith("/api/v1/") ? path.substring("/api/v1".length()) : path, item));
            api.setPaths(paths);
            api.setOpenapi("3.0.3");
            // swagger-core interpreta ejemplos decimales como números; preservar escala contractual.
            Schema<?> price = api.getComponents().getSchemas().get("PrecioResponse");
            price.getProperties().get("importe").setExample("150.00");
        };
    }
}
````


#### `src/main/java/com/example/reservations/infrastructure/config/ReservationConfiguration.java`


````java
package com.example.reservations.infrastructure.config;
import com.example.reservations.infrastructure.adapter.out.airport.ConfiguredAirportCatalog;
import com.example.reservations.application.port.in.ReservationUseCases;
import com.example.reservations.application.port.out.*;
import com.example.reservations.application.service.ReservationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import java.time.Clock;
import java.util.Arrays;
import java.util.stream.Collectors;
@Configuration(proxyBeanMethods = false)
public class ReservationConfiguration {
    @Bean @ConditionalOnMissingBean
    Clock reservationClock() { return Clock.systemUTC(); }
    @Bean @ConditionalOnMissingBean(AirportCatalog.class)
    AirportCatalog airportCatalog(@Value("${reservations.airports:}") String airports) {
        return new ConfiguredAirportCatalog(Arrays.stream(airports.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet()));
    }
    @Bean
    com.example.reservations.application.port.in.ListReservationsUseCase listReservationsUseCase(ReservationQueryPort queryPort) {
        return new com.example.reservations.application.service.ListReservationsService(queryPort);
    }
    @Bean
    ReservationUseCases reservationUseCases(ReservationStore store, BookingCatalog catalog,
                                           AirportCatalog airports, Clock clock) {
        return new ReservationService(store, catalog, airports, clock);
    }
}
````


#### `src/main/java/com/example/reservations/infrastructure/config/RestJsonConfiguration.java`


````java
package com.example.reservations.infrastructure.config;

import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class RestJsonConfiguration {
    @Bean Jackson2ObjectMapperBuilderCustomizer strictApiStrings() {
        return builder -> builder.postConfigurer(mapper -> {
            // Los IDs del contrato son cadenas: no convertir números/booleanos silenciosamente.
            var strings = mapper.coercionConfigFor(LogicalType.Textual);
            strings.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail);
            strings.setCoercion(CoercionInputShape.Float, CoercionAction.Fail);
            strings.setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
        });
    }
}
````


### Pruebas: com.example.reservations

#### `src/test/java/com/example/reservations/ArchitectureTest.java`


````java
package com.example.reservations;
import com.tngtech.archunit.junit.*;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
@AnalyzeClasses(packages = "com.example.reservations", importOptions = com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {
    @ArchTest static final ArchRule domain_is_pure = noClasses().that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "org.springframework..",
                    "..application..", "..infrastructure..");
    @ArchTest static final ArchRule application_is_pure = noClasses().that().resideInAPackage("..application..")
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "org.springframework..", "..infrastructure..");
    @ArchTest static final ArchRule jpa_does_not_escape = noClasses().that().resideOutsideOfPackage("..infrastructure.adapter.out.persistence..")
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "..infrastructure.adapter.out.persistence..");
    @ArchTest static final ArchRule web_stays_in_infrastructure = noClasses().that().resideOutsideOfPackage("..infrastructure..")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework.web..", "org.springframework.http..");
    @ArchTest static final ArchRule controllers_use_input_ports_only = noClasses().that().haveSimpleNameEndingWith("Controller")
            .and().resideInAPackage("..infrastructure.adapter.in.rest..")
            .should().dependOnClassesThat().resideInAnyPackage("..application.service..", "..application.port.out..", "..infrastructure.adapter.out..");
}
````


#### `src/test/java/com/example/reservations/TestFixtures.java`


````java
package com.example.reservations;
import com.example.reservations.domain.model.*;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
public final class TestFixtures {
    private TestFixtures() {}
    public static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");
    public static Usuario usuario() { return new Usuario(1L); }
    public static Pasajero pasajero(long id) { return new Pasajero(id, "Ana", "Pérez", LocalDate.of(1990, 1, 1)); }
    public static Segmento segmento(long id, String origin, String destination) {
        return new Segmento(id, origin, destination, "LATAM", LocalDateTime.of(2031, 1, 1, 10, 0));
    }
    public static Itinerario itinerario() {
        return new Itinerario(1L, new BigDecimal("100.00"), "PEN",
                List.of(new ItinerarioSegmento(segmento(1, "LIM", "CUZ"), 1)));
    }
    public static DatosReserva datos() { return new DatosReserva(1L, 1L, Set.of(1L)); }
    public static Reserva nueva(String key) { return Reserva.crear(usuario(), itinerario(), List.of(pasajero(1)), key); }
    public static Reserva persisted() {
        return new Reserva(1L, usuario(), itinerario(), List.of(pasajero(1)), "key", Reserva.Estado.ACTIVA, 0);
    }
    public static ReservationEvent event(Reserva r, ReservationEvent.Type type) {
        return new ReservationEvent(UUID.randomUUID(), type, r, NOW);
    }
}
````


### Pruebas: com.example.reservations.application.service

#### `src/test/java/com/example/reservations/application/service/ListReservationsServiceTest.java`


````java
package com.example.reservations.application.service;
import com.example.reservations.application.port.in.*;
import com.example.reservations.application.port.out.ReservationQueryPort;
import com.example.reservations.domain.model.Reserva;
import org.junit.jupiter.api.Test;
import java.util.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ListReservationsServiceTest {
    final ReservationQueryPort port = mock(ReservationQueryPort.class);
    final ListReservationsService service = new ListReservationsService(port);
    Reserva withId(long id) {
        Reserva r = persisted();
        return new Reserva(id, r.usuario(), r.itinerario(), r.pasajeros(), "key-" + id, r.estado(), 0);
    }
    @Test void emptyAndFinalPagesHaveNoCursor() {
        ReservationQuery query = new ReservationQuery(null, null, 20, null);
        when(port.findAfter(null, null, 0, 21)).thenReturn(List.of());
        assertThat(service.list(query)).isEqualTo(new ReservationPage(List.of(), null));
        when(port.findAfter(null, null, 0, 21)).thenReturn(List.of(persisted()));
        assertThat(service.list(query).siguienteCursor()).isNull();
    }
    @Test void fetchesOneExtraAndResumesWithoutOffset() {
        ReservationQuery first = new ReservationQuery(1L, Reserva.Estado.ACTIVA, 1, null);
        when(port.findAfter(1L, Reserva.Estado.ACTIVA, 0, 2)).thenReturn(List.of(withId(1), withId(2)));
        ReservationPage page = service.list(first);
        assertThat(page.items()).extracting(Reserva::id).containsExactly(1L);
        assertThat(page.siguienteCursor()).isNotBlank();
        when(port.findAfter(1L, Reserva.Estado.ACTIVA, 1, 2)).thenReturn(List.of(withId(2)));
        ReservationPage next = service.list(new ReservationQuery(1L, Reserva.Estado.ACTIVA, 1, page.siguienteCursor()));
        assertThat(next.items()).extracting(Reserva::id).containsExactly(2L);
        assertThat(next.siguienteCursor()).isNull();
    }
    @Test void rejectsMalformedAndIncompatibleCursorsBeforeQuerying() {
        var original = new ReservationQuery(1L, Reserva.Estado.ACTIVA, 20, null);
        String cursor = ReservationCursor.encode(10, original);
        for (ReservationQuery query : List.of(
                new ReservationQuery(2L, Reserva.Estado.ACTIVA, 20, cursor),
                new ReservationQuery(1L, Reserva.Estado.CANCELADA, 20, cursor),
                new ReservationQuery(1L, Reserva.Estado.ACTIVA, 10, cursor),
                new ReservationQuery(null, null, 20, "%%%"),
                new ReservationQuery(null, null, 20, "YQ"),
                new ReservationQuery(null, null, 20, ReservationCursor.encode(0, new ReservationQuery(null, null, 20, null))),
                new ReservationQuery(null, null, 20, "djF8YWJjfC18LXwyMA"))) {
            assertThatIllegalArgumentException().isThrownBy(() -> service.list(query));
        }
        verifyNoInteractions(port);
    }
    @Test void boundsAndImmutabilityAreEnforced() {
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationQuery(0L, null, 20, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationQuery(null, null, 0, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationQuery(null, null, 101, null));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationQuery(null, null, 20, ""));
        assertThatIllegalArgumentException().isThrownBy(() -> new ReservationQuery(null, null, 20, "a".repeat(2049)));
        List<Reserva> source = new ArrayList<>(List.of(persisted()));
        var page = new ReservationPage(source, null); source.clear();
        assertThat(page.items()).hasSize(1);
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> page.items().clear());
    }
}
````


#### `src/test/java/com/example/reservations/application/service/ReservationServiceTest.java`


````java
package com.example.reservations.application.service;
import com.example.reservations.domain.model.*;
import com.example.reservations.application.port.out.*;
import com.example.reservations.domain.exception.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import java.time.*;
import java.util.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@ExtendWith(MockitoExtension.class)
class ReservationServiceTest {
    @Mock ReservationStore store;
    @Mock BookingCatalog catalog;
    @Mock AirportCatalog airports;
    ReservationService service;
    @BeforeEach void setup() { service = new ReservationService(store, catalog, airports, Clock.fixed(NOW, ZoneOffset.UTC)); }
    void references() {
        when(catalog.findUsuario(1L)).thenReturn(Optional.of(usuario()));
        when(catalog.findItinerario(1L)).thenReturn(Optional.of(itinerario()));
        when(catalog.findPasajeros(Set.of(1L))).thenReturn(List.of(pasajero(1)));
    }
    void validAirports() { when(airports.exists(anyString())).thenReturn(true); }
    @Test void createsUsingAuthoritativeCatalogAndReturnsGeneratedId() {
        references(); validAirports();
        when(store.saveWithEvent(any(), eq(-1L), any())).thenReturn(persisted());
        assertThat(service.create(datos(), "key")).isEqualTo(persisted());
        ArgumentCaptor<ReservationEvent> event = ArgumentCaptor.forClass(ReservationEvent.class);
        verify(store).saveWithEvent(eq(nueva("key")), eq(-1L), event.capture());
        assertThat(event.getValue().type()).isEqualTo(ReservationEvent.Type.CREATED);
        assertThat(event.getValue().occurredAt()).isEqualTo(NOW);
        verify(airports).exists("LIM"); verify(airports).exists("CUZ");
    }
    @Test void findHasNoWriteSideEffects() {
        when(store.findById(1L)).thenReturn(Optional.of(persisted()));
        assertThat(service.find(1L)).isEqualTo(persisted());
        verifyNoInteractions(catalog, airports);
        verify(store).findById(1L); verifyNoMoreInteractions(store);
    }
    @Test void modifiesPassengersAndRecordsEvent() {
        when(store.findById(1L)).thenReturn(Optional.of(persisted()));
        when(catalog.findUsuario(1L)).thenReturn(Optional.of(usuario()));
        when(catalog.findItinerario(1L)).thenReturn(Optional.of(itinerario()));
        when(catalog.findPasajeros(Set.of(2L))).thenReturn(List.of(pasajero(2)));
        validAirports();
        Reserva changed = persisted().modificar(usuario(), itinerario(), List.of(pasajero(2)));
        when(store.saveWithEvent(eq(changed), eq(0L), any())).thenReturn(changed);
        assertThat(service.modify(1L, 0, new DatosReserva(1L, 1L, Set.of(2L)))).isEqualTo(changed);
        verify(store).saveWithEvent(eq(changed), eq(0L), argThat(e -> e.type() == ReservationEvent.Type.MODIFIED));
    }
    @Test void identicalModificationDoesNotPublishEvent() {
        references(); validAirports();
        when(store.findById(1L)).thenReturn(Optional.of(persisted()));
        assertThat(service.modify(1L, 0, datos()).version()).isZero();
        verify(store, never()).saveWithEvent(any(), anyLong(), any());
    }
    @Test void cancellationDoesNotDependOnExternalCatalogs() {
        when(store.findById(1L)).thenReturn(Optional.of(persisted()));
        Reserva cancelled = persisted().cancelar();
        when(store.saveWithEvent(eq(cancelled), eq(0L), any())).thenReturn(cancelled);
        assertThat(service.cancel(1L, 0)).isEqualTo(cancelled);
        verifyNoInteractions(catalog, airports);
        verify(store).saveWithEvent(eq(cancelled), eq(0L), argThat(e -> e.type() == ReservationEvent.Type.CANCELLED));
    }
    @Test void cancellationIsIdempotentAndCancelledReservationsCannotChange() {
        when(store.findById(1L)).thenReturn(Optional.of(persisted().cancelar()));
        assertThat(service.cancel(1L, 1).version()).isEqualTo(1);
        assertThatIllegalStateException().isThrownBy(() -> service.modify(1L, 1, datos()));
        verifyNoInteractions(catalog, airports);
        verify(store, never()).saveWithEvent(any(), anyLong(), any());
    }
    @Test void rejectsMissingAndStaleReservations() {
        assertThatThrownBy(() -> service.find(1L)).isInstanceOf(ReservationNotFoundException.class);
        assertThatThrownBy(() -> service.modify(1L, 0, datos())).isInstanceOf(ReservationNotFoundException.class);
        assertThatThrownBy(() -> service.cancel(1L, 0)).isInstanceOf(ReservationNotFoundException.class);
        when(store.findById(1L)).thenReturn(Optional.of(persisted().cancelar()));
        assertThatThrownBy(() -> service.cancel(1L, 0)).isInstanceOf(VersionConflictException.class);
        assertThatThrownBy(() -> service.modify(1L, 0, datos())).isInstanceOf(VersionConflictException.class);
        verify(store, never()).saveWithEvent(any(), anyLong(), any());
    }
    @Test void rejectsMissingMasterReferences() {
        assertThatThrownBy(() -> service.create(datos(), "key")).isInstanceOf(ReferenceNotFoundException.class);
        when(catalog.findUsuario(1L)).thenReturn(Optional.of(usuario()));
        assertThatThrownBy(() -> service.create(datos(), "key")).isInstanceOf(ReferenceNotFoundException.class);
        when(catalog.findItinerario(1L)).thenReturn(Optional.of(itinerario()));
        assertThatThrownBy(() -> service.create(datos(), "key")).isInstanceOf(ReferenceNotFoundException.class);
        verifyNoInteractions(store, airports);
    }
    @Test void rejectsUnknownAirportsAndProviderFailuresWithoutWriting() {
        references();
        assertThatThrownBy(() -> service.create(datos(), "key")).isInstanceOf(UnknownAirportException.class).hasMessageContaining("LIM");
        when(airports.exists("LIM")).thenReturn(true);
        assertThatThrownBy(() -> service.create(datos(), "key")).isInstanceOf(UnknownAirportException.class).hasMessageContaining("CUZ");
        RuntimeException unavailable = new RuntimeException("Unavailable");
        when(airports.exists("LIM")).thenThrow(unavailable);
        assertThatThrownBy(() -> service.create(datos(), "key")).isSameAs(unavailable);
        verifyNoInteractions(store);
    }
    @Test void validatesAllSegmentsAndDeduplicatesAirportLookups() {
        when(catalog.findUsuario(1L)).thenReturn(Optional.of(usuario()));
        when(catalog.findPasajeros(Set.of(1L))).thenReturn(List.of(pasajero(1)));
        Itinerario multi = new Itinerario(1L, itinerario().precio(), "PEN", List.of(
                new ItinerarioSegmento(segmento(1, "LIM", "CUZ"), 1),
                new ItinerarioSegmento(segmento(2, "CUZ", "AQP"), 2)));
        when(catalog.findItinerario(1L)).thenReturn(Optional.of(multi)); validAirports();
        service.create(datos(), "key");
        verify(airports, times(1)).exists("CUZ"); verify(airports).exists("AQP");
    }
    @Test void rejectsPastAndPresentDepartures() {
        when(catalog.findUsuario(1L)).thenReturn(Optional.of(usuario()));
        when(catalog.findPasajeros(Set.of(1L))).thenReturn(List.of(pasajero(1)));
        for (int offset : new int[]{0, -1}) {
            Segmento past = new Segmento(1L, "LIM", "CUZ", "LATAM", LocalDateTime.ofInstant(NOW.plusSeconds(offset), ZoneOffset.UTC));
            when(catalog.findItinerario(1L)).thenReturn(Optional.of(new Itinerario(1L, itinerario().precio(), "PEN", List.of(new ItinerarioSegmento(past, 1)))));
            assertThatIllegalArgumentException().isThrownBy(() -> service.create(datos(), "key"));
        }
        verifyNoInteractions(store, airports);
    }
    @Test void propagatesConcurrentWriteAndIdempotencyConflicts() {
        when(store.findById(1L)).thenReturn(Optional.of(persisted()));
        when(store.saveWithEvent(any(), eq(0L), any())).thenThrow(new VersionConflictException());
        assertThatThrownBy(() -> service.cancel(1L, 0)).isInstanceOf(VersionConflictException.class);
        references(); validAirports();
        doThrow(new DuplicateReservationException()).when(store).saveWithEvent(any(), eq(-1L), any());
        assertThatThrownBy(() -> service.create(datos(), "key")).isInstanceOf(DuplicateReservationException.class);
    }
    @Test void validatesArguments() {
        assertThatNullPointerException().isThrownBy(() -> service.find(null));
        assertThatIllegalArgumentException().isThrownBy(() -> service.find(0L));
        assertThatIllegalArgumentException().isThrownBy(() -> service.cancel(1L, -1));
        assertThatIllegalArgumentException().isThrownBy(() -> service.modify(1L, -1, datos()));
        assertThatNullPointerException().isThrownBy(() -> service.create(null, "key"));
    }
}
````


### Pruebas: com.example.reservations.domain.model

#### `src/test/java/com/example/reservations/domain/model/ModelTest.java`


````java
package com.example.reservations.domain.model;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;

class ModelTest {
    @Test void validatesIdentifiersTextAndRequiredFields() {
        assertThatNullPointerException().isThrownBy(() -> new Usuario(null));
        assertThatIllegalArgumentException().isThrownBy(() -> new Usuario(0L));
        assertThatIllegalArgumentException().isThrownBy(() -> new Pasajero(1L, " ", "Pérez", LocalDate.now()));
        assertThatIllegalArgumentException().isThrownBy(() -> new Pasajero(1L, "a".repeat(101), "Pérez", LocalDate.now()));
        assertThatNullPointerException().isThrownBy(() -> new Pasajero(1L, null, "Pérez", LocalDate.now()));
        assertThatNullPointerException().isThrownBy(() -> new Pasajero(1L, "Ana", "Pérez", null));
        assertThatIllegalArgumentException().isThrownBy(() -> segmento(1, "LIM", "LIM"));
        assertThatIllegalArgumentException().isThrownBy(() -> segmento(1, "x".repeat(11), "LIM"));
        assertThatNullPointerException().isThrownBy(() -> new Segmento(1L, "LIM", "CUZ", "LATAM", null));
    }
    @ParameterizedTest @ValueSource(strings = {"-0.01", "10000000000", "1.001"})
    void rejectsInvalidPrices(String price) {
        assertThatThrownBy(() -> new Itinerario(1L, new BigDecimal(price), "PEN", itinerario().segmentos()))
                .isInstanceOf(RuntimeException.class);
    }
    @ParameterizedTest @NullSource @ValueSource(strings = {"", "pen", "PE", "PENX", "P3N"})
    void rejectsInvalidCurrency(String currency) {
        assertThatThrownBy(() -> new Itinerario(1L, BigDecimal.ZERO, currency, itinerario().segmentos()))
                .isInstanceOf(RuntimeException.class);
    }
    @Test void preservesOrderWithoutRequiringContiguousPositions() {
        List<ItinerarioSegmento> source = new ArrayList<>(List.of(
                new ItinerarioSegmento(segmento(2, "CUZ", "AQP"), 5),
                new ItinerarioSegmento(segmento(1, "LIM", "CUZ"), 1)));
        Itinerario route = new Itinerario(1L, BigDecimal.ZERO, "USD", source);
        source.clear();
        assertThat(route.segmentos()).extracting(ItinerarioSegmento::orden).containsExactly(1, 5);
        assertThat(route.precio()).isEqualByComparingTo("0");
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> route.segmentos().clear());
    }
    @Test void rejectsInvalidItineraryLinks() {
        assertThatIllegalArgumentException().isThrownBy(() -> new ItinerarioSegmento(segmento(1, "LIM", "CUZ"), 0));
        assertThatNullPointerException().isThrownBy(() -> new ItinerarioSegmento(null, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new Itinerario(1L, BigDecimal.ONE, "PEN", List.of()));
        for (List<ItinerarioSegmento> links : List.of(
                List.of(new ItinerarioSegmento(segmento(1, "LIM", "CUZ"), 1), new ItinerarioSegmento(segmento(1, "LIM", "CUZ"), 2)),
                List.of(new ItinerarioSegmento(segmento(1, "LIM", "CUZ"), 1), new ItinerarioSegmento(segmento(2, "CUZ", "AQP"), 1)))) {
            assertThatIllegalArgumentException().isThrownBy(() -> new Itinerario(1L, BigDecimal.ONE, "PEN", links));
        }
    }
    @Test void validatesReservationPassengersAndIdempotency() {
        assertThatIllegalArgumentException().isThrownBy(() -> Reserva.crear(usuario(), itinerario(), List.of(), "key"));
        assertThatIllegalArgumentException().isThrownBy(() -> Reserva.crear(usuario(), itinerario(), List.of(pasajero(1), pasajero(1)), "key"));
        assertThatIllegalArgumentException().isThrownBy(() -> nueva(" "));
        assertThatIllegalArgumentException().isThrownBy(() -> nueva("x".repeat(101)));
        assertThatIllegalArgumentException().isThrownBy(() -> new DatosReserva(1L, 1L, Set.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> new DatosReserva(1L, 1L, Set.of(-1L)));
        assertThatIllegalArgumentException().isThrownBy(() -> new Reserva(null, usuario(), itinerario(), List.of(pasajero(1)), "key", Reserva.Estado.ACTIVA, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new Reserva(1L, usuario(), itinerario(), List.of(pasajero(1)), "key", Reserva.Estado.ACTIVA, -1));
        assertThatIllegalArgumentException().isThrownBy(() -> new Reserva(null, usuario(), itinerario(), List.of(pasajero(1)), "key", Reserva.Estado.CANCELADA, 0));
    }
    @Test void transitionsAreImmutableAndNoOpsDoNotIncrementVersion() {
        Reserva initial = persisted();
        assertThat(initial.modificar(usuario(), itinerario(), List.of(pasajero(1)))).isSameAs(initial);
        Reserva modified = initial.modificar(usuario(), itinerario(), List.of(pasajero(2), pasajero(1)));
        assertThat(initial.version()).isZero();
        assertThat(modified.version()).isEqualTo(1);
        assertThat(modified.pasajeros()).extracting(Pasajero::id).containsExactly(1L, 2L);
        Reserva cancelled = modified.cancelar();
        assertThat(cancelled.version()).isEqualTo(2);
        assertThat(cancelled.estado()).isEqualTo(Reserva.Estado.CANCELADA);
        assertThat(cancelled.cancelar()).isSameAs(cancelled);
        assertThatIllegalStateException().isThrownBy(() -> cancelled.modificar(usuario(), itinerario(), List.of(pasajero(1))));
        Reserva max = new Reserva(1L, usuario(), itinerario(), List.of(pasajero(1)), "key", Reserva.Estado.ACTIVA, Long.MAX_VALUE);
        assertThatExceptionOfType(ArithmeticException.class).isThrownBy(max::cancelar);
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> initial.pasajeros().clear());
    }
    @Test void eventKeepsIdentityAndTimeWhenDatabaseAssignsId() {
        ReservationEvent event = event(nueva("key"), ReservationEvent.Type.CREATED);
        ReservationEvent persisted = event.withReservation(persisted());
        assertThat(persisted.eventId()).isEqualTo(event.eventId());
        assertThat(persisted.occurredAt()).isEqualTo(NOW);
        assertThat(persisted.reservation().id()).isEqualTo(1L);
        assertThatNullPointerException().isThrownBy(() -> new ReservationEvent(null, event.type(), event.reservation(), NOW));
        assertThatNullPointerException().isThrownBy(() -> new ReservationEvent(event.eventId(), null, event.reservation(), NOW));
        assertThatNullPointerException().isThrownBy(() -> new ReservationEvent(event.eventId(), event.type(), null, NOW));
        assertThatNullPointerException().isThrownBy(() -> new ReservationEvent(event.eventId(), event.type(), event.reservation(), null));
    }
}
````


### Pruebas: com.example.reservations.infrastructure.adapter.in.rest

#### `src/test/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationControllerTest.java`


````java
package com.example.reservations.infrastructure.adapter.in.rest;
import com.example.reservations.application.port.in.*;
import com.example.reservations.domain.exception.*;
import com.example.reservations.domain.model.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.util.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(ReservationController.class)
@Import({ReservationHttpMapper.class, ReservationEtags.class,
        com.example.reservations.infrastructure.config.RestJsonConfiguration.class})
class ReservationControllerTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ReservationEtags etags;
    @Autowired ReservationHttpMapper mapper;
    @MockitoBean ReservationUseCases reservations;
    @MockitoBean ListReservationsUseCase listing;
    final String body = "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}";
    final String modifyBody = "{\"itinerarioId\":\"1\",\"pasajeroIds\":[\"2\"]}";
    String tag(Reserva r) { return etags.of(mapper.toResponse(r)); }
    @Test void createsDtoWithLocationAndEtagAndPassesClientKey() throws Exception {
        when(reservations.create(datos(), "client-key")).thenReturn(persisted());
        mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "client-key")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(header().string("Location", "/api/v1/reservas/1"))
                .andExpect(header().string("ETag", tag(persisted())))
                .andExpect(jsonPath("$.id").value("1"))
                .andExpect(jsonPath("$.itinerario.precio.importe").value("100.00"))
                .andExpect(jsonPath("$.itinerario.segmentos[0].fechaVuelo").value("2031-01-01T10:00:00Z"))
                .andExpect(jsonPath("$.version").doesNotExist()).andExpect(jsonPath("$.idempotencyKey").doesNotExist());
        verify(reservations).create(datos(), "client-key");
    }
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"usuarioId\":null,\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}",
            "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[]}",
            "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\",\"1\"]}",
            "{\"usuarioId\":\" \",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}",
            "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[null]}",
            "{\"usuarioId\":1,\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}",
            "{\"usuarioId\":true,\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}",
            "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[1.5]}",
            "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"],\"extra\":true}", "{"})
    void invalidBodiesNeverReachPorts(String invalid) throws Exception {
        mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400)).andExpect(jsonPath("$.codigo").value("SOLICITUD_INVALIDA"))
                .andExpect(jsonPath("$.instance").value("/api/v1/reservas"));
        verifyNoInteractions(reservations, listing);
    }
    @Test void keyIsRequiredAndValidatedBeforePort() throws Exception {
        mvc.perform(post("/api/v1/reservas").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        for (String key : List.of("", "bad key", "a".repeat(101))) {
            mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(reservations, listing);
    }
    @Test void duplicateKeyIs409WithoutLeakingExceptionDetails() throws Exception {
        when(reservations.create(any(), anyString())).thenThrow(new DuplicateReservationException());
        mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("CLAVE_IDEMPOTENCIA_UTILIZADA"));
    }
    @Test void getsDtoAndNotFoundAsProblem() throws Exception {
        when(reservations.find(1L)).thenReturn(persisted());
        mvc.perform(get("/api/v1/reservas/1")).andExpect(status().isOk())
                .andExpect(header().string("ETag", tag(persisted()))).andExpect(jsonPath("$.estado").value("ACTIVA"));
        when(reservations.find(2L)).thenThrow(new ReservationNotFoundException(2L));
        mvc.perform(get("/api/v1/reservas/2")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("RECURSO_NO_ENCONTRADO"));
    }
    @Test void listsWithDefaultsAndFilters() throws Exception {
        when(listing.list(new ReservationQuery(null, null, 20, null))).thenReturn(new ReservationPage(List.of(), null));
        mvc.perform(get("/api/v1/reservas")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.siguienteCursor").value(org.hamcrest.Matchers.nullValue()));
        when(listing.list(new ReservationQuery(1L, Reserva.Estado.ACTIVA, 5, "abc")))
                .thenReturn(new ReservationPage(List.of(persisted()), "next"));
        mvc.perform(get("/api/v1/reservas").param("usuarioId", "1").param("estado", "ACTIVA").param("limite", "5").param("cursor", "abc"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.siguienteCursor").value("next"));
    }
    @Test void rejectsInvalidQueryAndIdsBeforePorts() throws Exception {
        for (String limit : List.of("0", "101", "bad")) {
            mvc.perform(get("/api/v1/reservas").param("limite", limit)).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/v1/reservas").param("estado", "CONFIRMADA")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/reservas").param("cursor", "")).andExpect(status().isBadRequest());
        for (String id : List.of("0", "-1", "999999999999999999999999", "abc", "01")) {
            mvc.perform(get("/api/v1/reservas/" + id)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(reservations, listing);
    }
    @Test void translatesIfMatchIntoExpectedVersionAndPreservesOwner() throws Exception {
        Reserva changed = persisted().modificar(usuario(), itinerario(), List.of(pasajero(2)));
        when(reservations.find(1L)).thenReturn(persisted());
        when(reservations.modify(1L, 0, new DatosReserva(1L, 1L, Set.of(2L)))).thenReturn(changed);
        mvc.perform(put("/api/v1/reservas/1").header("If-Match", tag(persisted())).contentType(MediaType.APPLICATION_JSON).content(modifyBody))
                .andExpect(status().isOk()).andExpect(header().string("ETag", tag(changed))).andExpect(jsonPath("$.revision").value("1"));
        verify(reservations).modify(1L, 0, new DatosReserva(1L, 1L, Set.of(2L)));
    }
    @Test void staleTagAndAtomicRaceBothReturn409() throws Exception {
        when(reservations.find(1L)).thenReturn(persisted());
        mvc.perform(put("/api/v1/reservas/1").header("If-Match", tag(persisted().cancelar())).contentType(MediaType.APPLICATION_JSON).content(modifyBody))
                .andExpect(status().isConflict());
        verify(reservations, never()).modify(anyLong(), anyLong(), any());
        when(reservations.modify(anyLong(), anyLong(), any())).thenThrow(new VersionConflictException());
        mvc.perform(put("/api/v1/reservas/1").header("If-Match", tag(persisted())).contentType(MediaType.APPLICATION_JSON).content(modifyBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("REVISION_DESACTUALIZADA"));
    }
    @Test void missingWeakWildcardAndMultipleEtagsAreRejectedBeforeUseCases() throws Exception {
        mvc.perform(delete("/api/v1/reservas/1")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/reservas/1").contentType(MediaType.APPLICATION_JSON).content(modifyBody)).andExpect(status().isBadRequest());
        for (String value : List.of("*", "W/" + tag(persisted()), "invalid", tag(persisted()) + "," + tag(persisted()))) {
            mvc.perform(delete("/api/v1/reservas/1").header("If-Match", value)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(reservations, listing);
    }
    @Test void cancelReturnsCancelledDtoAndNewEtag() throws Exception {
        when(reservations.find(1L)).thenReturn(persisted());
        when(reservations.cancel(1L, 0)).thenReturn(persisted().cancelar());
        mvc.perform(delete("/api/v1/reservas/1").header("If-Match", tag(persisted())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CANCELADA"))
                .andExpect(header().string("ETag", tag(persisted().cancelar())));
        verify(reservations).cancel(1L, 0);
    }
    @Test void mapsActualCoreExceptionTypesAndSanitizesUnexpectedFailures() throws Exception {
        for (RuntimeException failure : List.of(new DomainException("internal detail"),
                new UnknownAirportException("secret"), new ReferenceNotFoundException("usuario", 9L))) {
            doThrow(failure).when(reservations).create(any(), anyString());
            mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        doThrow(new ReferenceNotFoundException("pasajeros", 9L)).when(reservations).create(any(), anyString());
        mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
        when(reservations.find(1L)).thenReturn(persisted());
        when(reservations.modify(anyLong(), anyLong(), any())).thenThrow(new ReservationNotModifiableException());
        mvc.perform(put("/api/v1/reservas/1").header("If-Match", tag(persisted())).contentType(MediaType.APPLICATION_JSON).content(modifyBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("RESERVA_CANCELADA"));
        doThrow(new RuntimeException("SELECT password FROM secret_table")).when(reservations).find(1L);
        var result = mvc.perform(get("/api/v1/reservas/1")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.codigo").value("ERROR_INTERNO")).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("password", "secret_table", "stackTrace");
    }
    @Test void protocolErrorsAlsoUseProblemDetail() throws Exception {
        mvc.perform(post("/api/v1/reservas").contentType(MediaType.TEXT_PLAIN).content("bad"))
                .andExpect(status().isUnsupportedMediaType()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(patch("/api/v1/reservas/1")).andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405));
        mvc.perform(get("/api/v1/no-existe")).andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }
    @Test void etagCoversSharedDataAndResourceIdentityNotOnlyVersion() {
        Reserva base = persisted();
        Reserva other = new Reserva(2L, base.usuario(), base.itinerario(), base.pasajeros(), "other", base.estado(), 0);
        Itinerario priceChanged = new Itinerario(base.itinerario().id(), new java.math.BigDecimal("101.00"), "PEN", base.itinerario().segmentos());
        Reserva reprChanged = new Reserva(1L, base.usuario(), priceChanged, base.pasajeros(), "key", base.estado(), 0);
        assertThat(tag(base)).isNotEqualTo(tag(other)).isNotEqualTo(tag(reprChanged));
    }
}
````


### Pruebas: com.example.reservations.infrastructure.adapter.out.airport

#### `src/test/java/com/example/reservations/infrastructure/adapter/out/airport/ConfiguredAirportCatalogTest.java`


````java
package com.example.reservations.infrastructure.adapter.out.airport;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
class ConfiguredAirportCatalogTest {
    @Test void onlyAcceptsExplicitlyConfiguredAirportsAndCopiesInput() {
        Set<String> input = new HashSet<>(Set.of("LIM", "CUZ"));
        ConfiguredAirportCatalog catalog = new ConfiguredAirportCatalog(input);
        input.add("AQP");
        assertThat(catalog.exists("LIM")).isTrue();
        assertThat(catalog.exists("AQP")).isFalse();
        assertThat(new ConfiguredAirportCatalog(Set.of()).exists("LIM")).isFalse();
    }
}
````


### Pruebas: com.example.reservations.infrastructure.adapter.out.persistence

#### `src/test/java/com/example/reservations/infrastructure/adapter/out/persistence/PersistenceMapperTest.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;
class PersistenceMapperTest {
    final PersistenceMapper mapper = new PersistenceMapper();
    @Test void mapsEveryMasterInBothDirectionsWithOrderedLinks() {
        assertThat(mapper.toDomain(mapper.toJpa(usuario()))).isEqualTo(usuario());
        assertThat(mapper.toDomain(mapper.toJpa(pasajero(1)))).isEqualTo(pasajero(1));
        Segmento segment = segmento(1, "LIM", "CUZ");
        assertThat(mapper.toDomain(mapper.toJpa(segment))).isEqualTo(segment);
        Itinerario route = new Itinerario(1L, itinerario().precio(), "USD", List.of(
                new ItinerarioSegmento(segmento(2, "CUZ", "AQP"), 2), new ItinerarioSegmento(segment, 1)));
        ItinerarioJpa entity = mapper.toJpa(route);
        assertThat(mapper.toDomain(entity)).isEqualTo(route);
        assertThat(entity.segmentos.getFirst().id).isEqualTo(new ItinerarioSegmentoId(1L, 1L));
        assertThat(entity.segmentos.getFirst().itinerario).isSameAs(entity);
    }
    @Test void mapsReservationWithoutCopyingGeneratedIdOrVersion() {
        Reserva r = nueva("key");
        ReservaJpa entity = mapper.newEntity(r, mapper.toJpa(r.usuario()), mapper.toJpa(r.itinerario()), Set.of(mapper.toJpa(pasajero(1))));
        assertThat(entity.id).isNull(); assertThat(entity.version).isNull();
        entity.id = 1L; entity.version = 0L;
        assertThat(mapper.toDomain(entity)).isEqualTo(persisted());
        Reserva cancelled = persisted().cancelar();
        mapper.apply(cancelled, entity, entity.usuario, entity.itinerario, Set.copyOf(entity.pasajeros));
        assertThat(entity.estado).isEqualTo("CANCELADA");
        assertThat(entity.version).isZero();
        assertThat(entity.idempotencyKey).isEqualTo("key");
    }
    @Test void compositeKeyHasValueSemantics() {
        ItinerarioSegmentoId id = new ItinerarioSegmentoId(1L, 2L);
        assertThat(id).isEqualTo(id).isEqualTo(new ItinerarioSegmentoId(1L, 2L));
        assertThat(id.hashCode()).isEqualTo(new ItinerarioSegmentoId(1L, 2L).hashCode());
        assertThat(id).isNotEqualTo(null).isNotEqualTo("other")
                .isNotEqualTo(new ItinerarioSegmentoId(2L, 2L)).isNotEqualTo(new ItinerarioSegmentoId(1L, 3L));
    }
}
````


#### `src/test/java/com/example/reservations/infrastructure/adapter/out/persistence/PostgresPersistenceIT.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import com.example.reservations.domain.exception.*;
import com.example.reservations.application.port.in.ReservationUseCases;
import com.example.reservations.application.port.out.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import java.util.*;
import java.util.concurrent.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"reservations.airports=LIM,CUZ,AQP", "spring.jpa.properties.hibernate.generate_statistics=true",
                "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=OFF"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresPersistenceIT {
    private static final String SCHEMA = "test_bookings_" + UUID.randomUUID().toString().replace("-", "");
    private static PostgreSQLContainer<?> postgres;
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("TEST_DATABASE_URL");
        String user = System.getenv().getOrDefault("TEST_DATABASE_USER", "reservations");
        String password = System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "reservations_dev");
        if (url == null || url.isBlank()) {
            postgres = new PostgreSQLContainer<>("postgres:18-alpine").withDatabaseName("reservations_test");
            postgres.start();
            url = postgres.getJdbcUrl(); user = postgres.getUsername(); password = postgres.getPassword();
        }
        final String jdbcUrl = url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
        final String username = user, secret = password;
        registry.add("spring.datasource.url", () -> jdbcUrl);
        registry.add("spring.datasource.username", () -> username);
        registry.add("spring.datasource.password", () -> secret);
        registry.add("spring.flyway.schemas", () -> SCHEMA);
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired ReservationStore store;
    @Autowired BookingCatalog catalog;
    @Autowired ReservationUseCases service;
    @Autowired ObjectMapper json;
    @Autowired EntityManagerFactory emf;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired org.springframework.boot.test.web.client.TestRestTemplate http;

    private org.springframework.http.ResponseEntity<String> request(org.springframework.http.HttpMethod method,
            String path, String body, String header, String value) {
        var headers = new org.springframework.http.HttpHeaders();
        if (body != null) headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        if (header != null) headers.set(header, value);
        return http.exchange(path, method, new org.springframework.http.HttpEntity<>(body, headers), String.class);
    }
    private org.springframework.http.ResponseEntity<String> post(String key) {
        return request(org.springframework.http.HttpMethod.POST, "/api/v1/reservas",
                "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}", "Idempotency-Key", key);
    }

    @Test void completeHttpFlowPersistsChangesAndUsesConditionalWrites() throws Exception {
        var created = post("http-flow");
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        String location = created.getHeaders().getLocation().toString();
        String firstTag = created.getHeaders().getETag();
        var found = http.getForEntity(location, String.class);
        assertThat(found.getHeaders().getETag()).isEqualTo(firstTag);
        assertThat(json.readTree(found.getBody()).path("itinerario").path("segmentos").get(0).path("fechaVuelo").asText())
                .isEqualTo("2099-01-01T10:00:00Z");
        var changed = request(org.springframework.http.HttpMethod.PUT, location,
                "{\"itinerarioId\":\"2\",\"pasajeroIds\":[\"1\",\"2\"]}", "If-Match", firstTag);
        assertThat(changed.getStatusCode().value()).isEqualTo(200);
        assertThat(json.readTree(changed.getBody()).path("revision").asLong()).isEqualTo(1);
        assertThat(request(org.springframework.http.HttpMethod.DELETE, location, null, "If-Match", firstTag)
                .getStatusCode().value()).isEqualTo(409);
        var cancelled = request(org.springframework.http.HttpMethod.DELETE, location, null, "If-Match", changed.getHeaders().getETag());
        assertThat(cancelled.getStatusCode().value()).isEqualTo(200);
        assertThat(json.readTree(cancelled.getBody()).path("estado").asText()).isEqualTo("CANCELADA");
        assertThat(request(org.springframework.http.HttpMethod.DELETE, location, null, "If-Match", cancelled.getHeaders().getETag())
                .getHeaders().getETag()).isEqualTo(cancelled.getHeaders().getETag());
        assertThat(request(org.springframework.http.HttpMethod.PUT, location,
                "{\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}", "If-Match", cancelled.getHeaders().getETag())
                .getStatusCode().value()).isEqualTo(409);
        assertThat(post("http-flow").getStatusCode().value()).isEqualTo(409);
        assertThat(count("reserva")).isEqualTo(1);
        assertThat(count("reservation_outbox")).isEqualTo(3);
    }

    @Test void httpListingPaginatesWithoutDuplicatesAndRejectsChangedFilters() throws Exception {
        post("page-1"); post("page-2"); post("page-3");
        var first = json.readTree(http.getForObject("/api/v1/reservas?usuarioId=1&limite=2", String.class));
        assertThat(first.path("items").size()).isEqualTo(2);
        String cursor = first.path("siguienteCursor").asText();
        var second = json.readTree(http.getForObject("/api/v1/reservas?usuarioId=1&limite=2&cursor={cursor}", String.class, cursor));
        assertThat(second.path("items").size()).isEqualTo(1);
        assertThat(second.path("items").get(0).path("id").asText()).isEqualTo("3");
        assertThat(second.path("siguienteCursor").isNull()).isTrue();
        assertThat(http.getForEntity("/api/v1/reservas?usuarioId=1&limite=1&cursor={cursor}", String.class, cursor)
                .getStatusCode().value()).isEqualTo(400);
        var empty = json.readTree(http.getForObject("/api/v1/reservas?estado=CANCELADA", String.class));
        assertThat(empty.path("items").isEmpty()).isTrue();
    }

    @Test void concurrentHttpCreatesAndUpdatesReturnOneConflict() throws Exception {
        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<Integer> work = () -> { start.await(); return post("http-race").getStatusCode().value(); };
            var a = executor.submit(work); var b = executor.submit(work); start.countDown();
            assertThat(List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS))).containsExactlyInAnyOrder(201, 409);
            assertThat(count("reserva")).isEqualTo(1);
            long id = jdbc.queryForObject("SELECT id FROM reserva", Long.class);
            String path = "/api/v1/reservas/" + id;
            String tag = http.getForEntity(path, String.class).getHeaders().getETag();
            var gate = new CountDownLatch(1);
            var update = executor.submit(() -> { gate.await(); return request(org.springframework.http.HttpMethod.PUT, path,
                    "{\"itinerarioId\":\"2\",\"pasajeroIds\":[\"2\"]}", "If-Match", tag).getStatusCode().value(); });
            var cancel = executor.submit(() -> { gate.await(); return request(org.springframework.http.HttpMethod.DELETE, path,
                    null, "If-Match", tag).getStatusCode().value(); });
            gate.countDown();
            assertThat(List.of(update.get(20, TimeUnit.SECONDS), cancel.get(20, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
            assertThat(count("reservation_outbox")).isEqualTo(2);
            assertThat(service.find(id).version()).isEqualTo(1);
        }
    }

    @Test void runtimeOpenApiMatchesVersionedContractAndSwaggerIsAvailable() throws Exception {
        var response = http.getForEntity("/v3/api-docs", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        var actual = json.readTree(response.getBody());
        String yamlText = http.getForObject("/v3/api-docs.yaml", String.class);
        java.nio.file.Files.writeString(java.nio.file.Path.of("target/generated-openapi.yaml"), yamlText);
        var yaml = new com.fasterxml.jackson.databind.ObjectMapper(new com.fasterxml.jackson.dataformat.yaml.YAMLFactory());
        try (var contract = getClass().getResourceAsStream("/contracts/openapi.yaml")) {
            assertThat(contract).isNotNull();
            assertThat(actual).isEqualTo(yaml.readTree(contract));
        }
        assertThat(yaml.readTree(yamlText)).isEqualTo(actual);
        assertThat(actual.path("openapi").asText()).isEqualTo("3.0.3");
        assertThat(actual.path("paths").size()).isEqualTo(2);
        assertThat(actual.path("paths").path("/reservas").path("post").path("operationId").asText()).isEqualTo("crearReserva");
        assertThat(actual.path("components").path("schemas").path("ActualizarReservaRequest").path("properties").has("revisionEsperada")).isFalse();
        assertThat(http.getForEntity("/swagger-ui/index.html", String.class).getStatusCode().value()).isEqualTo(200);
    }

    @BeforeEach void seed() {
        // Sólo se modifica el esquema aleatorio creado por esta suite, nunca el esquema público.
        jdbc.execute("TRUNCATE reservation_outbox, reserva_pasajero, reserva, itinerario_segmento, itinerario, segmento, pasajero, usuario RESTART IDENTITY CASCADE");
        jdbc.execute("INSERT INTO usuario DEFAULT VALUES");
        jdbc.execute("INSERT INTO pasajero(nombre,apellido,fecha_nacimiento) VALUES ('Ana','Pérez','1990-01-01'),('Luis','Díaz','1988-02-02')");
        jdbc.execute("INSERT INTO segmento(origen,destino,aerolinea,fecha) VALUES ('LIM','CUZ','LATAM','2099-01-01 10:00'),('CUZ','AQP','LATAM','2099-01-01 14:00')");
        jdbc.execute("INSERT INTO itinerario(precio,moneda) VALUES (100.00,'PEN'),(200.00,'USD')");
        jdbc.execute("INSERT INTO itinerario_segmento(itinerario_id,segmento_id,orden) VALUES (1,2,2),(1,1,1),(2,1,1)");
    }
    @AfterAll void cleanup() {
        // SCHEMA siempre se genera internamente con [a-z0-9_]; ningún nombre viene del entorno.
        jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
        if (postgres != null) postgres.stop();
    }
    Reserva create(String key) { return service.create(new DatosReserva(1L, 1L, Set.of(1L)), key); }
    long count(String table) { return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class); }

    @Test void migrationsAndHibernateValidationStartTheApplication() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IN ('1','2')", Long.class)).isEqualTo(2);
        assertThat(service).isNotNull();
    }
    @Test void createsRoundTripsSharedReferencesAndAtomicOutbox() throws Exception {
        Reserva saved = create("create");
        assertThat(saved.id()).isPositive();
        assertThat(saved.version()).isZero();
        assertThat(store.findById(saved.id())).contains(saved);
        assertThat(saved.itinerario().segmentos()).extracting(ItinerarioSegmento::orden).containsExactly(1, 2);
        assertThat(catalog.findItinerario(2L).orElseThrow().segmentos().getFirst().segmento())
                .isEqualTo(saved.itinerario().segmentos().getFirst().segmento());
        assertThat(count("segmento")).isEqualTo(2);
        assertThat(count("pasajero")).isEqualTo(2);
        assertThat(count("reservation_outbox")).isEqualTo(1);
        String payload = jdbc.queryForObject("SELECT payload::text FROM reservation_outbox", String.class);
        ReservationEvent event = json.readValue(payload, ReservationEvent.class);
        assertThat(event.reservation()).isEqualTo(saved);
        assertThat(event.type()).isEqualTo(ReservationEvent.Type.CREATED);
    }
    @Test void timestampWithoutZonePreservesClockTimeOnReadAndWrite() {
        assertThat(catalog.findItinerario(1L).orElseThrow().segmentos().getFirst().segmento().fecha())
                .isEqualTo(java.time.LocalDateTime.of(2099, 1, 1, 10, 0));
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            SegmentoJpa entity = new SegmentoJpa();
            entity.origen = "AQP"; entity.destino = "LIM"; entity.aerolinea = "LATAM";
            entity.fecha = java.time.LocalDateTime.of(2099, 2, 1, 17, 30);
            em.persist(entity);
            em.flush();
        });
        assertThat(jdbc.queryForObject("SELECT to_char(fecha, 'YYYY-MM-DD HH24:MI') FROM segmento WHERE origen='AQP'", String.class))
                .isEqualTo("2099-02-01 17:30");
    }
    @Test void passengerOnlyModificationIncrementsRootVersionExactlyOnce() {
        Reserva saved = create("modify");
        Reserva changed = service.modify(saved.id(), 0, new DatosReserva(1L, 1L, Set.of(1L, 2L)));
        assertThat(changed.version()).isEqualTo(1);
        assertThat(store.findById(saved.id())).contains(changed);
        assertThat(count("reserva_pasajero")).isEqualTo(2);
        assertThat(count("pasajero")).isEqualTo(2);
        assertThat(count("reservation_outbox")).isEqualTo(2);
        assertThat(service.modify(saved.id(), 1, new DatosReserva(1L, 1L, Set.of(1L, 2L)))).isEqualTo(changed);
        assertThat(count("reservation_outbox")).isEqualTo(2);
    }
    @Test void changesItineraryWithoutDeletingSharedSegmentsAndCancelsIdempotently() {
        Reserva saved = create("itinerary");
        Reserva changed = service.modify(saved.id(), 0, new DatosReserva(1L, 2L, Set.of(2L)));
        assertThat(changed.itinerario().moneda()).isEqualTo("USD");
        assertThat(changed.version()).isEqualTo(1);
        Reserva cancelled = service.cancel(saved.id(), 1);
        assertThat(service.cancel(saved.id(), 2)).isEqualTo(cancelled);
        assertThat(cancelled.estado()).isEqualTo(Reserva.Estado.CANCELADA);
        assertThat(count("segmento")).isEqualTo(2);
        assertThat(count("itinerario_segmento")).isEqualTo(3);
        assertThat(count("reservation_outbox")).isEqualTo(3);
    }
    @Test void duplicateKeyCannotCreateAnotherReservationButUserCanRepeatItinerary() {
        create("key");
        assertThatThrownBy(() -> create("key")).isInstanceOf(DuplicateReservationException.class);
        create("different-key");
        assertThat(count("reserva")).isEqualTo(2);
        assertThat(count("reservation_outbox")).isEqualTo(2);
    }
    @Test void outboxFailureRollsBackNewReservationAndPassengerLinks() {
        Reserva first = create("first");
        UUID eventId = jdbc.queryForObject("SELECT id FROM reservation_outbox", UUID.class);
        Reserva next = Reserva.crear(first.usuario(), first.itinerario(), first.pasajeros(), "second");
        ReservationEvent duplicate = new ReservationEvent(eventId, ReservationEvent.Type.CREATED, next, NOW);
        assertThatThrownBy(() -> store.saveWithEvent(next, -1, duplicate)).isInstanceOf(PersistenceException.class);
        assertThat(count("reserva")).isEqualTo(1);
        assertThat(count("reserva_pasajero")).isEqualTo(1);
        assertThat(count("reservation_outbox")).isEqualTo(1);
    }
    @Test void outboxFailureAlsoRollsBackUpdatesAndVersion() {
        Reserva first = create("first");
        UUID eventId = jdbc.queryForObject("SELECT id FROM reservation_outbox", UUID.class);
        Reserva next = first.cancelar();
        assertThatThrownBy(() -> store.saveWithEvent(next, 0,
                new ReservationEvent(eventId, ReservationEvent.Type.CANCELLED, next, NOW)))
                .isInstanceOf(PersistenceException.class);
        assertThat(store.findById(first.id())).contains(first);
        assertThat(count("reservation_outbox")).isEqualTo(1);
    }
    @Test void staleWritesDoNotChangeStateOrPublishEvents() {
        Reserva first = create("first");
        service.modify(first.id(), 0, new DatosReserva(1L, 1L, Set.of(2L)));
        Reserva stale = first.cancelar();
        assertThatThrownBy(() -> store.saveWithEvent(stale, 0, event(stale, ReservationEvent.Type.CANCELLED)))
                .isInstanceOf(VersionConflictException.class);
        assertThat(count("reservation_outbox")).isEqualTo(2);
        assertThat(service.find(first.id()).estado()).isEqualTo(Reserva.Estado.ACTIVA);
    }
    @Test void databaseEnforcesJoinKeysOrderChecksAndForeignKeys() {
        for (String sql : List.of(
                "INSERT INTO itinerario_segmento VALUES (1,1,3)",
                "INSERT INTO itinerario_segmento VALUES (2,2,1)",
                "INSERT INTO itinerario_segmento VALUES (2,2,0)",
                "INSERT INTO itinerario_segmento VALUES (2,999,2)",
                "INSERT INTO itinerario(precio,moneda) VALUES (-1,'PEN')",
                "INSERT INTO itinerario(precio,moneda) VALUES (1,'pen')",
                "INSERT INTO segmento(origen,destino,aerolinea,fecha) VALUES ('LIM','LIM','LATAM',now())")) {
            assertThatThrownBy(() -> jdbc.execute(sql)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }
        create("links");
        assertThatThrownBy(() -> jdbc.execute("INSERT INTO reserva_pasajero VALUES (1,1)"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
    @Test void concurrentCreatesHaveOneWinner() throws Exception {
        List<Object> results = race(() -> create("same-key"), () -> create("same-key"));
        assertThat(results.stream().filter(Reserva.class::isInstance).count()).isEqualTo(1);
        assertThat(results.stream().filter(DuplicateReservationException.class::isInstance).count()).isEqualTo(1);
        assertThat(count("reserva")).isEqualTo(1);
        assertThat(count("reservation_outbox")).isEqualTo(1);
    }
    @Test void concurrentUpdatesHaveOneWinnerAndOneEvent() throws Exception {
        Reserva first = create("race");
        Reserva cancel = first.cancelar();
        Reserva modify = first.modificar(first.usuario(), first.itinerario(), catalog.findPasajeros(Set.of(2L)));
        List<Object> results = race(
                () -> store.saveWithEvent(cancel, 0, event(cancel, ReservationEvent.Type.CANCELLED)),
                () -> store.saveWithEvent(modify, 0, event(modify, ReservationEvent.Type.MODIFIED)));
        assertThat(results.stream().filter(Reserva.class::isInstance).count()).isEqualTo(1);
        assertThat(results.stream().filter(VersionConflictException.class::isInstance).count()).isEqualTo(1);
        assertThat(service.find(first.id()).version()).isEqualTo(1);
        assertThat(count("reservation_outbox")).isEqualTo(2);
    }
    @Test void singleReservationReadHasBoundedQueriesAndDetachedDomain() {
        Reserva first = create("read");
        var statistics = emf.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        Reserva found = store.findById(first.id()).orElseThrow();
        assertThat(found.itinerario().segmentos()).hasSize(2);
        assertThat(found.pasajeros()).hasSize(1);
        assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(6);
    }
    private List<Object> race(Callable<Reserva> a, Callable<Reserva> b) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Reserva> work : List.of(a, b)) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out");
                    try { return work.call(); } catch (RuntimeException ex) { return ex; }
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            return List.of(futures.get(0).get(20, TimeUnit.SECONDS), futures.get(1).get(20, TimeUnit.SECONDS));
        }
    }
}
````


#### `src/test/java/com/example/reservations/infrastructure/adapter/out/persistence/ReservationPersistenceAdapterTest.java`


````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import com.example.reservations.domain.exception.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.*;
import org.springframework.dao.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.SimpleTransactionStatus;
import java.sql.SQLException;
import java.util.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ReservationPersistenceAdapterTest {
    ReservaRepository repository = mock(ReservaRepository.class);
    PersistenceMapper mapper = mock(PersistenceMapper.class);
    EntityManager em = mock(EntityManager.class);
    ObjectMapper json = mock(ObjectMapper.class);
    PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
    ReservationPersistenceAdapter adapter;
    @BeforeEach void setup() {
        when(tx.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());
        adapter = new ReservationPersistenceAdapter(repository, mapper, em, json, tx);
    }
    @Test void rejectsInconsistentWriteContractsBeforeTransaction() {
        Reserva r = nueva("key");
        assertThatIllegalArgumentException().isThrownBy(() -> adapter.saveWithEvent(r, -2, event(r, ReservationEvent.Type.CREATED)));
        assertThatIllegalArgumentException().isThrownBy(() -> adapter.saveWithEvent(persisted(), -1, event(persisted(), ReservationEvent.Type.CREATED)));
        assertThatIllegalArgumentException().isThrownBy(() -> adapter.saveWithEvent(r, -1, event(r, ReservationEvent.Type.CANCELLED)));
        assertThatIllegalArgumentException().isThrownBy(() -> adapter.saveWithEvent(r, -1, event(nueva("other"), ReservationEvent.Type.CREATED)));
        Reserva cancelled = persisted().cancelar();
        assertThatIllegalArgumentException().isThrownBy(() -> adapter.saveWithEvent(cancelled, 0, event(cancelled, ReservationEvent.Type.MODIFIED)));
        assertThatIllegalArgumentException().isThrownBy(() -> adapter.saveWithEvent(cancelled, 0, event(cancelled, ReservationEvent.Type.CREATED)));
        verify(tx, never()).getTransaction(any());
    }
    @Test void onlyIdempotencyConstraintBecomesDuplicateError() {
        Reserva r = nueva("key");
        for (String constraint : List.of("uq_reserva_idempotency", "fk_reserva_usuario")) {
            ConstraintViolationException cause = new ConstraintViolationException("constraint", new SQLException("failure", "23505"), constraint);
            doThrow(new DataIntegrityViolationException("failure", cause)).when(repository).saveAndFlush(any());
            Class<? extends Throwable> expected = constraint.equals("uq_reserva_idempotency")
                    ? DuplicateReservationException.class : PersistenceException.class;
            assertThatThrownBy(() -> adapter.saveWithEvent(r, -1, event(r, ReservationEvent.Type.CREATED))).isInstanceOf(expected);
        }
        verify(tx, times(2)).rollback(any());
    }
    @Test void translatesOptimisticFailure() {
        Reserva r = nueva("key");
        when(repository.saveAndFlush(any())).thenThrow(new OptimisticLockingFailureException("race"));
        assertThatThrownBy(() -> adapter.saveWithEvent(r, -1, event(r, ReservationEvent.Type.CREATED)))
                .isInstanceOf(VersionConflictException.class);
    }
    @Test void serializationFailureRollsBackReservation() throws Exception {
        Reserva r = nueva("key");
        ReservaJpa entity = new ReservaJpa();
        when(repository.saveAndFlush(any())).thenReturn(entity);
        when(mapper.toDomain(entity)).thenReturn(persisted());
        when(json.writeValueAsString(any())).thenThrow(new JsonProcessingException("cannot serialize") {});
        assertThatThrownBy(() -> adapter.saveWithEvent(r, -1, event(r, ReservationEvent.Type.CREATED)))
                .isInstanceOf(PersistenceException.class);
        verify(tx).rollback(any());
        verify(em, never()).persist(any());
    }
    @Test void readsMapInsideTransaction() {
        ReservaJpa entity = new ReservaJpa();
        when(repository.findDetailedById(1L)).thenReturn(Optional.of(entity));
        when(mapper.toDomain(entity)).thenReturn(persisted());
        assertThat(adapter.findById(1L)).contains(persisted());
        assertThat(adapter.findById(2L)).isEmpty();
        verify(tx, times(2)).commit(any());
    }
}
````


### Pruebas: com.example.reservations.infrastructure.config

#### `src/test/java/com/example/reservations/infrastructure/config/ReservationConfigurationTest.java`


````java
package com.example.reservations.infrastructure.config;
import com.example.reservations.application.port.in.ReservationUseCases;
import com.example.reservations.application.port.out.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import java.time.Clock;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;
class ReservationConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ReservationConfiguration.class)
            .withBean(ReservationStore.class, () -> mock(ReservationStore.class))
            .withBean(ReservationQueryPort.class, () -> mock(ReservationQueryPort.class))
            .withBean(BookingCatalog.class, () -> mock(BookingCatalog.class));
    @Test void wiresServiceAndAnExplicitAirportCatalog() {
        runner.withPropertyValues("reservations.airports= LIM,CUZ, ,LIM").run(context -> {
            assertThat(context).hasSingleBean(ReservationUseCases.class).hasSingleBean(Clock.class);
            assertThat(context.getBean(AirportCatalog.class).exists("LIM")).isTrue();
            assertThat(context.getBean(AirportCatalog.class).exists("CUZ")).isTrue();
            assertThat(context.getBean(AirportCatalog.class).exists("AQP")).isFalse();
        });
    }
    @Test void emptyCatalogFailsClosedAndExternalImplementationCanReplaceIt() {
        runner.run(context -> assertThat(context.getBean(AirportCatalog.class).exists("LIM")).isFalse());
        AirportCatalog external = code -> code.equals("AQP");
        runner.withBean(AirportCatalog.class, () -> external).run(context ->
                assertThat(context.getBean(AirportCatalog.class)).isSameAs(external));
    }
}
````


### Recursos, contrato y configuración

#### `.env.example`


````text
DB_NAME=reservations
DB_USER=reservations
DB_PASSWORD=reservations_dev
DB_PORT=5433
# docker-dev.ps1 calcula DB_URL a partir de DB_PORT y DB_NAME.
# Para ejecutar desde el IDE, configurar estas variables en su entorno:
DB_URL=jdbc:postgresql://localhost:5433/reservations
AIRPORT_CODES=LIM,CUZ,AQP
````


#### `compose.yaml`


````yaml
# Docker Desktop en Windows 11: usar Linux containers (backend WSL 2).
# PostgreSQL se ejecuta en Docker; no requiere el servicio PostgreSQL de Windows.
services:
  postgres:
    image: postgres:18-alpine
    environment:
      POSTGRES_DB: ${DB_NAME:-reservations}
      POSTGRES_USER: ${DB_USER:-reservations}
      POSTGRES_PASSWORD: ${DB_PASSWORD:-reservations_dev}
      TZ: UTC
    ports:
      - "127.0.0.1:${DB_PORT:-5433}:5432"
    volumes:
      - postgres_data:/var/lib/postgresql
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U $$POSTGRES_USER -d $$POSTGRES_DB"]
      interval: 5s
      timeout: 5s
      retries: 12
    restart: unless-stopped
volumes:
  postgres_data:
````


#### `docs/api/openapi.yaml`


````yaml
openapi: 3.0.3
info:
  description: API sin seguridad en esta etapa. DTOs independientes del dominio. Fechas
    UTC; importes decimales como cadenas. ETag/If-Match para concurrencia. Las notificaciones
    se registran para entrega asíncrona.
  title: API de reservas de vuelos
  version: 1.1.0
servers:
- url: /api/v1
tags:
- description: "Creación, consulta, modificación y cancelación de reservas"
  name: Reservas
paths:
  /reservas:
    get:
      description: "Filtros AND; incluye canceladas si no se filtra estado. Orden\
        \ estable de alta ascendente. Cursores ligados a filtros y límite, sin instantá\
        nea entre páginas. Cursor inválido/incompatible: 400. Sin coincidencias: 200\
        \ con items vacío."
      operationId: listarReservas
      parameters:
      - in: query
        name: usuarioId
        required: false
        schema:
          type: string
          maxLength: 128
          minLength: 1
          pattern: "^[A-Za-z0-9_-]+$"
      - in: query
        name: estado
        required: false
        schema:
          $ref: "#/components/schemas/EstadoReserva"
      - in: query
        name: limite
        required: false
        schema:
          type: integer
          format: int32
          default: 20
          maximum: 100
          minimum: 1
      - in: query
        name: cursor
        required: false
        schema:
          type: string
          maxLength: 2048
          minLength: 1
      responses:
        "200":
          content:
            application/json:
              schema:
                $ref: "#/components/schemas/PaginaReservasResponse"
          description: Página de reservas
        "400":
          $ref: "#/components/responses/SolicitudInvalida"
        default:
          $ref: "#/components/responses/ErrorServicio"
      summary: Listar reservas con cursor
      tags:
      - Reservas
    post:
      description: "Referencias existentes. Idempotency-Key es global: reutilizar\
        \ una clave confirmada devuelve 409, incluso con el mismo cuerpo. No se crean\
        \ maestros. Valida aeropuertos y fechas futuras. Notificación asíncrona."
      operationId: crearReserva
      parameters:
      - description: "Clave única de la operación, generada por el cliente."
        in: header
        name: Idempotency-Key
        required: true
        schema:
          type: string
          maxLength: 100
          minLength: 0
          pattern: "^[A-Za-z0-9._:-]+$"
      requestBody:
        content:
          application/json:
            schema:
              $ref: "#/components/schemas/CrearReservaRequest"
        required: true
      responses:
        "201":
          content:
            application/json:
              schema:
                $ref: "#/components/schemas/ReservaResponse"
          description: Reserva creada
          headers:
            ETag:
              description: Copiar a If-Match para modificar
              schema:
                type: string
              style: simple
            Location:
              description: URI de la reserva
              schema:
                type: string
              style: simple
        "400":
          $ref: "#/components/responses/SolicitudInvalida"
        "404":
          $ref: "#/components/responses/NoEncontrado"
        "409":
          $ref: "#/components/responses/Conflicto"
        default:
          $ref: "#/components/responses/ErrorServicio"
      summary: Crear una reserva
      tags:
      - Reservas
  /reservas/{reservaId}:
    delete:
      description: "Cancelación lógica, sin cuerpo. Exige If-Match fuerte vigente;\
        \ ausencia/formato inválido: 400; desactualizado: 409. Repetir con ETag vigente\
        \ devuelve 200 sin nuevo evento. Conserva el recurso para GET."
      operationId: cancelarReserva
      parameters:
      - in: path
        name: reservaId
        required: true
        schema:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^[A-Za-z0-9_-]+$"
      - in: header
        name: If-Match
        required: true
        schema:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^\"[0-9]+-[a-f0-9]{64}\"$"
      responses:
        "200":
          content:
            application/json:
              schema:
                $ref: "#/components/schemas/ReservaResponse"
          description: Reserva cancelada
          headers:
            ETag:
              schema:
                type: string
              style: simple
        "400":
          $ref: "#/components/responses/SolicitudInvalida"
        "404":
          $ref: "#/components/responses/NoEncontrado"
        "409":
          $ref: "#/components/responses/Conflicto"
        default:
          $ref: "#/components/responses/ErrorServicio"
      summary: Cancelar una reserva
      tags:
      - Reservas
    get:
      description: Incluye reservas canceladas. Devuelve ETag para modificaciones
        posteriores.
      operationId: obtenerReserva
      parameters:
      - in: path
        name: reservaId
        required: true
        schema:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^[A-Za-z0-9_-]+$"
      responses:
        "200":
          content:
            application/json:
              schema:
                $ref: "#/components/schemas/ReservaResponse"
          description: Reserva vigente
          headers:
            ETag:
              schema:
                type: string
              style: simple
        "400":
          $ref: "#/components/responses/SolicitudInvalida"
        "404":
          $ref: "#/components/responses/NoEncontrado"
        default:
          $ref: "#/components/responses/ErrorServicio"
      summary: Obtener una reserva
      tags:
      - Reservas
    put:
      description: "Reemplaza itinerario y pasajeros; propietario inmutable. If-Match\
        \ debe ser el ETag fuerte completo de la lectura previa. No se aceptan listas,\
        \ comodín ni tags débiles. Falta/formato inválido: 400; desactualizado: 409\
        \ por decisión contractual. Una cancelada no admite cambios. Sin cambios devuelve\
        \ misma revisión; no genera evento adicional."
      operationId: actualizarReserva
      parameters:
      - in: path
        name: reservaId
        required: true
        schema:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^[A-Za-z0-9_-]+$"
      - in: header
        name: If-Match
        required: true
        schema:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^\"[0-9]+-[a-f0-9]{64}\"$"
      requestBody:
        content:
          application/json:
            schema:
              $ref: "#/components/schemas/ActualizarReservaRequest"
        required: true
      responses:
        "200":
          content:
            application/json:
              schema:
                $ref: "#/components/schemas/ReservaResponse"
          description: Reserva actualizada
          headers:
            ETag:
              schema:
                type: string
              style: simple
        "400":
          $ref: "#/components/responses/SolicitudInvalida"
        "404":
          $ref: "#/components/responses/NoEncontrado"
        "409":
          $ref: "#/components/responses/Conflicto"
        default:
          $ref: "#/components/responses/ErrorServicio"
      summary: Reemplazar los datos editables
      tags:
      - Reservas
components:
  responses:
    Conflicto:
      content:
        application/problem+json:
          schema:
            $ref: "#/components/schemas/ErrorResponse"
      description: "CLAVE_IDEMPOTENCIA_UTILIZADA, REVISION_DESACTUALIZADA o RESERVA_CANCELADA.\
        \ HTTP 409."
    ErrorServicio:
      content:
        application/problem+json:
          schema:
            $ref: "#/components/schemas/ErrorResponse"
      description: "Error de protocolo HTTP, error interno o indisponibilidad. No\
        \ incluye mensajes internos."
    NoEncontrado:
      content:
        application/problem+json:
          schema:
            $ref: "#/components/schemas/ErrorResponse"
      description: "Reserva, itinerario o pasajero inexistente. HTTP 404."
    SolicitudInvalida:
      content:
        application/problem+json:
          schema:
            $ref: "#/components/schemas/ErrorResponse"
      description: "Datos, parámetros, JSON o cabeceras inválidos; usuario o aeropuerto\
        \ desconocido. HTTP 400."
  schemas:
    ActualizarReservaRequest:
      type: object
      additionalProperties: false
      properties:
        itinerarioId:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^[A-Za-z0-9_-]+$"
        pasajeroIds:
          type: array
          items:
            type: string
            maxLength: 128
            minLength: 0
            pattern: "^[A-Za-z0-9_-]+$"
          minItems: 1
          uniqueItems: true
      required:
      - itinerarioId
      - pasajeroIds
    CrearReservaRequest:
      type: object
      additionalProperties: false
      properties:
        itinerarioId:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^[A-Za-z0-9_-]+$"
        pasajeroIds:
          type: array
          items:
            type: string
            maxLength: 128
            minLength: 0
            pattern: "^[A-Za-z0-9_-]+$"
          minItems: 1
          uniqueItems: true
        usuarioId:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^[A-Za-z0-9_-]+$"
      required:
      - itinerarioId
      - pasajeroIds
      - usuarioId
    DetalleError:
      type: object
      properties:
        campo:
          type: string
        mensaje:
          type: string
      required:
      - campo
      - mensaje
    ErrorResponse:
      type: object
      properties:
        codigo:
          type: string
        detail:
          type: string
        detalles:
          type: array
          items:
            $ref: "#/components/schemas/DetalleError"
        instance:
          type: string
          format: uri
        status:
          type: integer
          format: int32
          maximum: 599
          minimum: 400
        title:
          type: string
        type:
          type: string
          format: uri
      required:
      - codigo
      - detail
      - instance
      - status
      - title
      - type
    EstadoReserva:
      type: string
      enum:
      - ACTIVA
      - CANCELADA
    ItinerarioResponse:
      type: object
      properties:
        id:
          type: string
        precio:
          $ref: "#/components/schemas/PrecioResponse"
        segmentos:
          type: array
          description: Orden ascendente; id y orden únicos dentro del itinerario.
          items:
            $ref: "#/components/schemas/SegmentoResponse"
          minItems: 1
      required:
      - id
      - precio
      - segmentos
    PaginaReservasResponse:
      type: object
      properties:
        items:
          type: array
          items:
            $ref: "#/components/schemas/ReservaResponse"
          maxItems: 100
        siguienteCursor:
          type: string
          description: Cursor opaco; null al terminar.
          maxLength: 2048
          minLength: 1
          nullable: true
      required:
      - items
      - siguienteCursor
    PasajeroResponse:
      type: object
      properties:
        apellido:
          type: string
          example: Pérez
          maxLength: 100
          minLength: 1
        fechaNacimiento:
          type: string
          format: date
          example: 1990-01-01
        id:
          type: string
        nombre:
          type: string
          example: Ana
          maxLength: 100
          minLength: 1
      required:
      - apellido
      - fechaNacimiento
      - id
      - nombre
    PrecioResponse:
      type: object
      description: "Precio del itinerario, no implica un cobro ni multiplicación por\
        \ pasajeros."
      properties:
        importe:
          type: string
          example: "150.00"
          pattern: "^(0|[1-9][0-9]{0,9})\\.[0-9]{2}$"
        moneda:
          type: string
          example: PEN
          pattern: "^[A-Z]{3}$"
      required:
      - importe
      - moneda
    ReservaResponse:
      type: object
      properties:
        estado:
          $ref: "#/components/schemas/EstadoReserva"
        id:
          type: string
          example: "100"
          maxLength: 128
          minLength: 1
          pattern: "^[A-Za-z0-9_-]+$"
        itinerario:
          $ref: "#/components/schemas/ItinerarioResponse"
        pasajeros:
          type: array
          items:
            $ref: "#/components/schemas/PasajeroResponse"
          minItems: 1
        revision:
          type: string
          description: Revisión informativa; para modificar copiar el header ETag
            a If-Match.
          example: "0"
        usuario:
          $ref: "#/components/schemas/UsuarioResponse"
      required:
      - estado
      - id
      - itinerario
      - pasajeros
      - revision
      - usuario
    SegmentoResponse:
      type: object
      properties:
        aerolinea:
          type: string
          example: LATAM
          maxLength: 100
          minLength: 1
        destino:
          type: string
          example: CUZ
          maxLength: 10
          minLength: 1
        fechaVuelo:
          type: string
          format: date-time
          example: 2030-12-01T15:00:00Z
        id:
          type: string
        orden:
          type: integer
          format: int32
          minimum: 1
        origen:
          type: string
          example: LIM
          maxLength: 10
          minLength: 1
      required:
      - aerolinea
      - destino
      - fechaVuelo
      - id
      - orden
      - origen
    UsuarioResponse:
      type: object
      properties:
        id:
          type: string
          example: "10"
      required:
      - id
````


#### `pom.xml`


````xml
<?xml version="1.0" encoding="UTF-8"?>

<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">

    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>3.5.16</version>
        <relativePath/>
    </parent>

    <groupId>com.example</groupId>
    <artifactId>flight-reservations</artifactId>
    <version>0.0.1-SNAPSHOT</version>

    <name>Flight Reservations</name>
    <description>Esqueleto hexagonal de reservas de vuelos</description>

    <properties>
        <java.version>21</java.version>
    </properties>

    <dependencies>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-validation</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springdoc</groupId>
            <artifactId>springdoc-openapi-starter-webmvc-ui</artifactId>
            <version>2.8.17</version>
        </dependency>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-data-jpa</artifactId>
        </dependency>
        <dependency>
            <groupId>org.postgresql</groupId>
            <artifactId>postgresql</artifactId>
            <scope>runtime</scope>
        </dependency>
        <dependency>
            <groupId>org.flywaydb</groupId>
            <artifactId>flyway-core</artifactId>
        </dependency>
        <dependency>
            <groupId>org.flywaydb</groupId>
            <artifactId>flyway-database-postgresql</artifactId>
        </dependency>
        <dependency>
            <groupId>org.testcontainers</groupId>
            <artifactId>postgresql</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>com.tngtech.archunit</groupId>
            <artifactId>archunit-junit5</artifactId>
            <version>1.4.1</version>
            <scope>test</scope>
        </dependency>

        <!-- Base de Spring Boot -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter</artifactId>
        </dependency>

        <!-- API REST + Tomcat embebido -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>

        <!-- Spring Boot Actuator -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-actuator</artifactId>
        </dependency>

        <!-- Testing -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>

    </dependencies>

    <build>
        <resources>
            <resource><directory>src/main/resources</directory></resource>
            <resource>
                <directory>docs/api</directory>
                <targetPath>contracts</targetPath>
                <includes><include>openapi.yaml</include></includes>
            </resource>
        </resources>
        <plugins>

            <!-- Plugin de Spring Boot -->
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
            </plugin>

            <!-- Cobertura de pruebas -->
            <plugin>
                <groupId>org.jacoco</groupId>
                <artifactId>jacoco-maven-plugin</artifactId>
                <version>0.8.13</version>

                <executions>

                    <execution>
                        <goals>
                            <goal>prepare-agent</goal>
                        </goals>
                    </execution>

                    <execution>
                        <id>report</id>
                        <phase>verify</phase>
                        <goals>
                            <goal>report</goal>
                        </goals>
                    </execution>

                </executions>
            </plugin>

        </plugins>
    </build>

    <profiles>
        <profile>
            <id>integration</id>
            <build>
                <plugins>
                    <plugin>
                        <groupId>org.apache.maven.plugins</groupId>
                        <artifactId>maven-failsafe-plugin</artifactId>
                        <executions>
                            <execution>
                                <goals><goal>integration-test</goal><goal>verify</goal></goals>
                            </execution>
                        </executions>
                    </plugin>
                </plugins>
            </build>
        </profile>
    </profiles>

</project>
````


#### `README.md`


````markdown
# Reservas de vuelos — API HTTP y arquitectura hexagonal

Java 21, Spring Boot 3.5.16, Maven, PostgreSQL, Spring Data JPA y Flyway. Importar `pom.xml` en el IDE.

La entrega completa de esta etapa, con inventario por paquete y contenido de cada archivo, está en [docs/07-adaptador-http.md](docs/07-adaptador-http.md).

Validación del 1 de noviembre de 2026: `docker-dev.ps1 Test -MavenRepository .tools/repository` terminó en **BUILD SUCCESS**, con 72 pruebas unitarias/de arquitectura y 17 de integración, sin fallos, errores ni omisiones. Se usó PostgreSQL 18.6 en Docker Desktop, HTTP real en puerto aleatorio y comparación completa del contrato runtime con el YAML. También se verificaron Swagger UI en 8080 y la validez OpenAPI 3.0.3 del documento y sus ejemplos. Permanece el aviso de Flyway sobre PostgreSQL 18 descrito en el historial; no impidió la validación.

## API implementada — etapa 07

La especificación está en [docs/api/openapi.yaml](docs/api/openapi.yaml), en OpenAPI 3.0.3. Los cinco endpoints están implementados mediante DTOs propios, validación declarativa, mappers y errores `ProblemDetail`. La propiedad de una reserva no es editable. Springdoc genera automáticamente el contrato desde controllers y esquemas; la integración compara el documento completo del runtime con el YAML versionado, ignorando solamente el orden de las propiedades de objetos.

| Método | Ruta | Resultado |
| --- | --- | --- |
| POST | `/api/v1/reservas` | 201, Location y ETag; requiere Idempotency-Key |
| GET | `/api/v1/reservas/{reservaId}` | 200 y ETag; 404 si no existe |
| GET | `/api/v1/reservas` | 200, items y siguienteCursor; filtros usuarioId/estado, limite 1..100 |
| PUT | `/api/v1/reservas/{reservaId}` | 200 y ETag; reemplaza itinerarioId/pasajeroIds; requiere If-Match |
| DELETE | `/api/v1/reservas/{reservaId}` | 200 y ETag; cancelación lógica; requiere If-Match |

Tras ejecutar `docker-dev.ps1 Run`, abrir [Swagger UI](http://localhost:8080/swagger-ui/index.html), [OpenAPI JSON](http://localhost:8080/v3/api-docs) o [OpenAPI YAML](http://localhost:8080/v3/api-docs.yaml). `PORT` permite cambiar 8080. No se expone un endpoint de confirmación porque no existe en el contrato ni en los casos de uso del repositorio recibido.

El contrato pasa de 1.0.0 a 1.1.0 para incorporar los requisitos explícitos de esta etapa: `revisionEsperada` del cuerpo/query se sustituye por `If-Match`, y los errores anteriores por ProblemDetail (`type`, `title`, `status`, `detail`, `instance`, `codigo` y detalles opcionales). Son cambios incompatibles para clientes del documento de diseño anterior. Los IDs se transportan como cadenas; esta implementación admite enteros positivos decimales canónicos representables en Long. Los importes y la revisión también son cadenas; las fechas de vuelo son ISO-8601 UTC.

Copiar íntegramente el ETag recibido, incluyendo comillas, al header If-Match. Su hash cubre el DTO completo y la identidad del recurso. Headers faltantes o inválidos producen 400. ETag desactualizado produce **409 por requisito contractual**, en lugar del 412 habitual de HTTP. No se admiten tags débiles, comodines ni listas. La versión leída después de validar el tag se entrega al caso de uso y al locking de la base. Si otro escritor gana durante la operación, también se devuelve 409. Una reserva cancelada permanece consultable; repetir DELETE con su ETag vigente no crea otro evento.

La clave de idempotencia la genera el cliente. Su reutilización devuelve 409, incluso si el cuerpo coincide. Usuario o aeropuerto desconocido: 400; reserva, itinerario o pasajero inexistente: 404. Los errores de protocolo conservan sus estados (por ejemplo 405/415) con ProblemDetail. Los errores inesperados no revelan mensajes internos. No hay envío síncrono a notificaciones.

## Cambios respecto al proyecto recibido

El código recibido estaba en `domain` y `application`, con `BookingDetails`, UUID y puertos sin implementaciones; no contenía un stub en memoria ni clases Vuelo/Asiento. Se reemplazó por la estructura solicitada:

```text
com.example.reservations
  domain.model              Usuario, Pasajero, Segmento, ItinerarioSegmento, Itinerario, Reserva
  application.port.in      ReservationUseCases, ListReservationsUseCase, ReservationQuery, ReservationPage
  application.port.out     ReservationStore, BookingCatalog, AirportCatalog, NotificationGateway, ReservationQueryPort
  application.service      ReservationService, ListReservationsService, ReservationCursor
  domain.exception          Errores independientes del framework
  infrastructure.adapter.in.rest           Controllers, DTOs, mapper, ETags y manejo de errores
  infrastructure.adapter.out.persistence   Entidades JPA, repositorios internos, mapper y adaptadores
  infrastructure.adapter.out.airport       Catálogo explícito configurable para desarrollo
  infrastructure.adapter.out.notification  Reservado para worker de envío
  infrastructure.config                    Composición de los casos de uso y OpenAPI
```

Se conserva el paquete base real `com.example.reservations`. En esta etapa se trasladan los puertos/servicios desde domain hacia application y los adaptadores/configuración hacia infrastructure. Las firmas de escritura de ReservationUseCases se mantienen; sólo se añaden puertos puros de listado. No se agrega seguridad.

## PostgreSQL con Docker Desktop en Windows 11

Docker ejecuta PostgreSQL dentro de un contenedor Linux. No hace falta iniciar ni instalar el servicio PostgreSQL de Windows. Docker Desktop debe estar abierto y usar **Linux containers** (backend WSL 2).

Desde la carpeta que contiene `pom.xml`:

```powershell
# Iniciar la base en Docker y esperar a que este lista
.\scripts\docker-dev.ps1 Up

# Iniciar la base si hace falta y arrancar Spring Boot con esa conexion
.\scripts\docker-dev.ps1 Run

# Ejecutar unitarias e integracion contra PostgreSQL de Docker
.\scripts\docker-dev.ps1 Test

# Consultar estado o detener sin borrar los datos
.\scripts\docker-dev.ps1 Status
.\scripts\docker-dev.ps1 Down
```

El script localiza Docker Desktop aunque una terminal abierta antes de instalarlo no tenga `docker.exe` en el PATH. Usa explicitamente el contexto local `desktop-linux`, sin cambiar el contexto global ni las variables permanentes de Windows. Si PowerShell bloquea un script descargado, se puede ejecutar con `powershell -ExecutionPolicy Bypass -File .\scripts\docker-dev.ps1 Up`; la politica cambia solamente para ese proceso.

La conexión por defecto es `jdbc:postgresql://127.0.0.1:5433/reservations`, usuario `reservations` y contraseña de desarrollo `reservations_dev`. El puerto 5433 evita usar el puerto habitual 5432 de una instalación local. Compose expone el puerto sólo en localhost y conserva los datos en el volumen `postgres_data`, montado en `/var/lib/postgresql` para PostgreSQL 18.

Para personalizar la base, copiar `.env.example` a `.env` antes del primer arranque y ajustar `DB_NAME`, `DB_USER`, `DB_PASSWORD` y `DB_PORT`. El script obtiene la configuración efectiva de Compose y pasa la misma URL y credenciales a Spring y a las pruebas. Cambiar usuario/contraseña en `.env` no modifica las credenciales de un volumen ya inicializado; no se elimina ningún volumen automáticamente.

`Run` usa `AIRPORT_CODES` del entorno y, si no está definido, los códigos de desarrollo `LIM,CUZ,AQP`. Al finalizar restaura el entorno anterior. Desde el IDE se pueden usar los valores de conexión por defecto o configurar sus variables manualmente. Spring no carga `.env` por sí solo.

El contexto aplica Flyway y ejecuta `ddl-auto=validate`. Arranca Tomcat y permanece atendiendo HTTP hasta Ctrl+C. El contenedor de base de datos permanece encendido. No se crean datos maestros de ejemplo; los IDs de usuario, itinerario y pasajeros deben existir antes de crear una reserva. Las pruebas preparan sus propios maestros en un esquema aislado.

La acción `Test` ejecuta las pruebas en un esquema temporal propio dentro del contenedor de Compose y lo elimina al terminar; no borra las tablas de la aplicación. No usa la instalación de PostgreSQL de Windows. La opción avanzada de ejecutar `mvnw -Pintegration verify` sin variables `TEST_DATABASE_*` conserva el soporte Testcontainers para contenedores efímeros.

Referencia: [Docker Desktop para Windows](https://docs.docker.com/desktop/setup/install/windows-install/).

## Migraciones y diferencias con el DDL adjunto

- `V1__normalized_booking_model.sql`: reproduce las siete tablas, claves, restricciones e índices del DDL adjunto.
- `V2__currency_version_status_and_outbox.sql`: añade `itinerario.moneda`, `reserva.estado`, `reserva.version` y la outbox transaccional.

El adjunto no incluía moneda ni locking optimista, aunque se mencionan en la tarea. Estas extensiones quedan separadas y explícitas. V1/V2 están preparadas para una base nueva. Si ya existe una base sin historial Flyway, se requiere revisar su esquema y establecer un baseline de manera controlada. No se activa `baseline-on-migrate` automáticamente.

Si V1 ya contiene itinerarios, V2 necesita una migración de datos previa que asigne su moneda real; no se inventa una moneda por defecto. No se deben modificar migraciones ya aplicadas.

El DDL original usa `TIMESTAMP` sin zona para segmentos. Se mapea a `LocalDateTime` y se adopta la convención UTC. Los productores de datos maestros deben respetarla. Los eventos utilizan `Instant` y `TIMESTAMP WITH TIME ZONE`. El mapeo JDBC directo de java.time evita desplazar las fechas locales por la zona horaria de la JVM; una prueba comprueba lectura y escritura exactas.

## Dominio y relaciones

- IDs `Long` corresponden a `BIGINT GENERATED ALWAYS AS IDENTITY`. Sólo una reserva nueva tiene ID nulo.
- Reserva tiene un usuario, un itinerario y varios pasajeros. Cancelación lógica mediante estado; no hay borrado físico.
- Precio usa `BigDecimal` con dos decimales, hasta `NUMERIC(12,2)`, y moneda de tres letras mayúsculas.
- Segmentos compartidos mediante `itinerario_segmento`, mapeado con entidad y clave embebida. El orden es positivo, único por itinerario y no tiene que ser contiguo.
- `reserva_pasajero` usa `@ManyToMany` sin cascadas. No requiere una clase JPA adicional porque sólo contiene las dos FKs de la relación.
- Los snapshots de dominio son inmutables. El mapper ordena segmentos y pasajeros; ningún puerto expone entidades JPA.
- Crear/modificar resuelve IDs desde el catálogo persistido y valida fechas futuras y aeropuertos de todos los segmentos. No acepta precios o pasajeros arbitrarios desde el consumidor.
- No se crean, modifican ni eliminan maestros en cascada al guardar reservas. El mapeo inverso de maestros está disponible para futuras importaciones, pero no constituye un API de CRUD de maestros.

Los puertos cambian lo necesario para el nuevo modelo: UUID pasa a Long, `DatosReserva` contiene las referencias N:M, la creación recibe clave de idempotencia y `saveWithEvent` retorna la reserva con su ID generado. Se añade `BookingCatalog` para resolver referencias existentes. `DatosReserva` es un comando interno, no un DTO REST.

## Concurrencia e idempotencia

`UNIQUE(idempotency_key)` es global, igual al DDL. Dos creaciones con la misma clave tienen un ganador; la otra produce `DuplicateReservationException`. No se devuelve automáticamente una reserva previa ni se afirma que las solicitudes tienen el mismo contenido. Otra clave permite legítimamente otra reserva del mismo usuario e itinerario.

`@Version` protege la raíz Reserva. El servicio comprueba la versión esperada y Hibernate incluye la versión en el UPDATE. Un cambio exclusivo en la colección de pasajeros también incrementa la versión. Una operación sin cambios no escribe ni genera evento. Una cancelación repetida con la versión actual es idempotente; con versión antigua produce conflicto.

El adaptador ejecuta una transacción propia (`REQUIRES_NEW`) y captura también errores del commit. Es la unidad de trabajo completa; no debe envolverse esperando que participe en otra transacción de escritura. Se mantiene la reserva y su evento outbox de forma atómica. Una violación distinta de `uq_reserva_idempotency` no se confunde con un duplicado de solicitud.

No hay envío síncrono a notificaciones. La outbox conserva un snapshot JSONB con el ID real y versión persistida. Un worker futuro deberá implementar entrega al menos una vez, confirmación, backoff, reclamación por lease y deduplicación por eventId. Ese worker no forma parte de esta etapa.

## Volumen y consultas

Se conservan los cuatro índices de FKs del DDL y se añade un índice parcial para eventos pendientes. Asociaciones LAZY, proyecciones a dominio dentro de la transacción, `open-in-view=false`, fetch graph por ID y batch fetch evitan traer tablas completas.

No se expone `findAll()` en los puertos. El listado pagina por ID ascendente con cursor y obtiene como máximo limite+1 IDs antes de cargar asociaciones. Cada página usa una transacción de lectura REPEATABLE_READ; no pagina un join-fetch de colecciones. Los cursores están ligados a filtros y límite; no son credenciales ni conservan una instantánea entre páginas. Un cursor inválido o incompatible produce 400. La aplicación no importa Page ni Specification. El pool de 10 conexiones es una base configurable, no una prueba de capacidad para 100k registros ni una garantía de rendimiento.

El locking actual protege reservas; cambios concurrentes en datos maestros, inventario, asientos o sobreventa requieren reglas adicionales que no se han inventado aquí.

## Pruebas

```powershell
# Unitarias y reglas de arquitectura; no requieren base ni Docker
.\mvnw.cmd clean verify

# Además: PostgreSQL real mediante Testcontainers (Docker activo)
.\mvnw.cmd -Pintegration clean verify
```

También puede ejecutarse la misma suite contra PostgreSQL disponible:

```powershell
$env:TEST_DATABASE_URL='jdbc:postgresql://localhost:5433/reservations'
$env:TEST_DATABASE_USER='reservations'
$env:TEST_DATABASE_PASSWORD='reservations_dev'
.\mvnw.cmd -Pintegration clean verify
```

La suite crea un esquema aleatorio propio y lo elimina al finalizar. No trunca tablas fuera de él. Si no se proporciona `TEST_DATABASE_URL`, Testcontainers inicia PostgreSQL 18; la ausencia de Docker hace fallar la suite de integración, no la omite silenciosamente.

Se verifican migraciones, validación Hibernate, relaciones compartidas, orden, restricciones, conflictos concurrentes reales, versión al cambiar pasajeros, rollback de altas/actualizaciones si falla la outbox y consultas acotadas. Los slices HTTP mockean sólo los puertos de entrada y comprueban validaciones, códigos, headers y sanitización. La integración arranca Tomcat en puerto aleatorio y ejercita HTTP real, listado, carreras de creación/escritura, Swagger y equivalencia completa del contrato. Las reglas ArchUnit impiden Spring/JPA en domain/application, Web fuera de infrastructure, entidades JPA fuera de persistencia y dependencias de controllers hacia servicios concretos o adaptadores de salida.

## Fuera de alcance

Autenticación, autorización, CORS específico de clientes, CRUD/importación de maestros, confirmación de reservas, pagos, inventario/asientos, sobreventa, cambios concurrentes de maestros y worker de entrega de notificaciones. La outbox registra eventos atómicamente pero no los envía todavía. No se ejecutó una prueba de carga de 100k registros. Los snapshots históricos de las etapas 05/06 no describen los paquetes y endpoints actuales.

Resultados: `target/surefire-reports` (unitarias) y `target/failsafe-reports` (integración). Cobertura: `target/site/jacoco/index.html`. La prueba de integración sustituye al antiguo test de arranque sin base, que ya no representa la aplicación con JPA.

## Fuentes técnicas

- [Spring Data JPA: persistencia y detección de entidades nuevas](https://docs.spring.io/spring-data/jpa/reference/jpa/entity-persistence.html)
- [Hibernate ORM 6.6: asociaciones y locking optimista](https://docs.hibernate.org/orm/6.6/userguide/html_single/)
- [Testcontainers: PostgreSQL](https://java.testcontainers.org/modules/databases/postgres/)



## Validación realizada — 27 de octubre de 2026

- Java 21.0.12.1, PostgreSQL 18.4 en instancia temporal aislada.
- Maven `-Pintegration verify`: BUILD SUCCESS.
- 41 pruebas unitarias/de arquitectura y 13 pruebas de integración; cero fallos, errores u omisiones.
- Migraciones V1/V2 aplicadas y esquema validado por Hibernate al arrancar el contexto completo.
- Regresión temporal verificada: lectura/escritura de TIMESTAMP sin desplazamiento de hora.
- La instancia temporal se detuvo al terminar.
- En la validación del 27 de octubre Docker no estaba disponible: el arranque de Compose y la ruta automática de Testcontainers no se ejecutaron. La suite de integración sí se ejecutó con PostgreSQL real mediante TEST_DATABASE_URL.
- Flyway 11.7.2, gestionado por Spring Boot, emite un aviso de que su versión declara compatibilidad probada hasta PostgreSQL 17. Las migraciones y pruebas sobre PostgreSQL 18.4 finalizaron correctamente; el aviso permanece visible.

El documento `docs/05-alineacion-dominio-persistencia.md` contiene el inventario agrupado y el contenido completo de los archivos entregados.


## Validación con Docker Desktop — 29 de octubre de 2026

- Docker Desktop 4.97.0, motor Linux 29.9.2 y Compose 5.6.1.
- `docker-dev.ps1 Up`: imagen descargada, volumen creado y contenedor saludable en `127.0.0.1:5433`.
- `docker-dev.ps1 Test`: 41 pruebas unitarias/de arquitectura y 13 de integración contra PostgreSQL 18.6 en Docker; cero fallos, errores u omisiones.
- `docker-dev.ps1 Run`: arranque correcto, V1/V2 aplicadas al esquema public de la base reservations y validación Hibernate correcta.
- El contenedor queda encendido y conserva los datos. No se utilizó ni modificó el servicio PostgreSQL instalado en Windows.
- Permanece el aviso de compatibilidad de Flyway con PostgreSQL 18 descrito arriba; no impidió las migraciones ni las pruebas.
- La validación utilizó la base de Compose; no se ejecutó la ruta alternativa de contenedores efímeros de Testcontainers.
````


#### `scripts/docker-dev.ps1`


````powershell
[CmdletBinding()]
param(
    [ValidateSet('Up', 'Run', 'Test', 'Status', 'Down')]
    [string]$Action = 'Up',
    [string]$MavenRepository
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$dockerCommand = Get-Command docker.exe -ErrorAction SilentlyContinue
$dockerPath = if ($dockerCommand) { $dockerCommand.Source } else { $null }
if (-not $dockerPath) {
    $candidates = @(
        (Join-Path $env:LOCALAPPDATA 'Programs\DockerDesktop\resources\bin\docker.exe'),
        (Join-Path $env:ProgramFiles 'Docker\Docker\resources\bin\docker.exe')
    )
    $dockerPath = $candidates | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
}
if (-not $dockerPath) {
    throw 'No se encontro Docker Desktop. Instalarlo y abrir una nueva terminal.'
}

function Invoke-ProjectDocker {
    param([string[]]$Arguments)
    & $dockerPath --context desktop-linux @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw 'Docker no pudo completar la operacion. Comprueba que Docker Desktop este iniciado en modo Linux containers.'
    }
}

# Cambios de entorno limitados a este proceso; no cambia PATH ni variables del sistema.
$savedEnvironment = @{}
foreach ($name in @('PATH', 'DB_URL', 'DB_USER', 'DB_PASSWORD', 'AIRPORT_CODES',
        'TEST_DATABASE_URL', 'TEST_DATABASE_USER', 'TEST_DATABASE_PASSWORD')) {
    $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}
Push-Location $projectRoot
try {
    # Tambien permite localizar docker-credential-desktop al descargar imagenes.
    $env:PATH = (Split-Path $dockerPath -Parent) + ';' + $env:PATH
    $engine = Invoke-ProjectDocker -Arguments @('info', '--format', '{{.OSType}}')
    if ($engine.Trim() -ne 'linux') { throw 'Este proyecto requiere Linux containers en Docker Desktop.' }

    if ($Action -eq 'Down') {
        Invoke-ProjectDocker -Arguments @('compose', 'down')
        Write-Host 'Contenedores detenidos. El volumen y sus datos se conservan.'
        return
    }
    if ($Action -eq 'Status') {
        Invoke-ProjectDocker -Arguments @('compose', 'ps')
        return
    }

    Invoke-ProjectDocker -Arguments @('compose', 'config', '--quiet')
    Invoke-ProjectDocker -Arguments @('compose', 'up', '-d', '--wait', '--wait-timeout', '120', 'postgres')
    if ($Action -eq 'Up') {
        Invoke-ProjectDocker -Arguments @('compose', 'ps')
        return
    }

    # Compose interpreta .env. La aplicacion y las pruebas reciben exactamente
    # los mismos valores; no se imprimen las credenciales ni el JSON resuelto.
    $configJson = Invoke-ProjectDocker -Arguments @('compose', 'config', '--format', 'json')
    $database = ($configJson -join "`n" | ConvertFrom-Json).services.postgres
    $port = $database.ports[0].published
    $databaseName = $database.environment.POSTGRES_DB
    $env:DB_URL = 'jdbc:postgresql://127.0.0.1:' + $port + '/' + $databaseName
    $env:DB_USER = $database.environment.POSTGRES_USER
    $env:DB_PASSWORD = $database.environment.POSTGRES_PASSWORD
    if (-not $env:AIRPORT_CODES) { $env:AIRPORT_CODES = 'LIM,CUZ,AQP' }

    $mavenArguments = @('-B')
    if ($MavenRepository) {
        $repositoryPath = if ([IO.Path]::IsPathRooted($MavenRepository)) {
            $MavenRepository
        } else {
            Join-Path $projectRoot $MavenRepository
        }
        $mavenArguments += '-Dmaven.repo.local=' + [IO.Path]::GetFullPath($repositoryPath)
    }
    if ($Action -eq 'Test') {
        $env:TEST_DATABASE_URL = $env:DB_URL
        $env:TEST_DATABASE_USER = $env:DB_USER
        $env:TEST_DATABASE_PASSWORD = $env:DB_PASSWORD
        $mavenArguments += @('-Pintegration', 'verify')
    } else {
        $mavenArguments += 'spring-boot:run'
    }
    & (Join-Path $projectRoot 'mvnw.cmd') @mavenArguments
    if ($LASTEXITCODE -ne 0) { throw 'Maven termino con errores; revisar la salida anterior.' }
} finally {
    foreach ($name in $savedEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], 'Process')
    }
    Pop-Location
}
````


#### `src/main/resources/application.properties`


````properties
spring.application.name=flight-reservations
spring.main.web-application-type=servlet
server.port=${PORT:8080}
spring.jackson.deserialization.fail-on-unknown-properties=true
spring.jackson.mapper.allow-coercion-of-scalars=false
server.error.include-message=never
server.error.include-stacktrace=never
springdoc.api-docs.version=OPENAPI_3_0
springdoc.paths-to-match=/api/v1/reservas/**,/api/v1/reservas
springdoc.swagger-ui.path=/swagger-ui.html
springdoc.override-with-generic-response=false
springdoc.writer-with-order-by-keys=true
spring.datasource.url=${DB_URL:jdbc:postgresql://localhost:5433/reservations}
spring.datasource.username=${DB_USER:reservations}
spring.datasource.password=${DB_PASSWORD:reservations_dev}
spring.datasource.hikari.maximum-pool-size=10
spring.datasource.hikari.connection-timeout=10000
spring.jpa.hibernate.ddl-auto=validate
spring.jpa.open-in-view=false
spring.jpa.properties.hibernate.jdbc.time_zone=UTC
spring.jpa.properties.hibernate.type.java_time_use_direct_jdbc=true
spring.jpa.properties.hibernate.default_batch_fetch_size=32
spring.jpa.properties.hibernate.jdbc.batch_size=32
spring.jpa.properties.hibernate.query.fail_on_pagination_over_collection_fetch=true
spring.flyway.enabled=true
spring.flyway.locations=classpath:db/migration
# Configurar explícitamente en desarrollo. En producción reemplazar AirportCatalog.
reservations.airports=${AIRPORT_CODES:}
management.endpoints.web.exposure.include=health,info
````


#### `src/main/resources/db/migration/V1__normalized_booking_model.sql`


````sql
CREATE TABLE usuario (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY
);


CREATE TABLE pasajero (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    nombre VARCHAR(100) NOT NULL,
    apellido VARCHAR(100) NOT NULL,
    fecha_nacimiento DATE NOT NULL
);


CREATE TABLE segmento (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    origen VARCHAR(10) NOT NULL,
    destino VARCHAR(10) NOT NULL,
    aerolinea VARCHAR(100) NOT NULL,
    fecha TIMESTAMP NOT NULL,

    CHECK (origen <> destino)
);


CREATE TABLE itinerario (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,

    precio NUMERIC(12, 2) NOT NULL,

    CHECK (precio >= 0)
);


CREATE TABLE itinerario_segmento (
    itinerario_id BIGINT NOT NULL,
    segmento_id BIGINT NOT NULL,
    orden INTEGER NOT NULL,

    PRIMARY KEY (itinerario_id, segmento_id),

    CONSTRAINT fk_itinerario_segmento_itinerario
        FOREIGN KEY (itinerario_id)
        REFERENCES itinerario(id),

    CONSTRAINT fk_itinerario_segmento_segmento
        FOREIGN KEY (segmento_id)
        REFERENCES segmento(id),

    CONSTRAINT uq_itinerario_orden
        UNIQUE (itinerario_id, orden),

    CHECK (orden > 0)
);


CREATE TABLE reserva (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,

    usuario_id BIGINT NOT NULL,
    itinerario_id BIGINT NOT NULL,

    idempotency_key VARCHAR(100) NOT NULL,

    CONSTRAINT fk_reserva_usuario
        FOREIGN KEY (usuario_id)
        REFERENCES usuario(id),

    CONSTRAINT fk_reserva_itinerario
        FOREIGN KEY (itinerario_id)
        REFERENCES itinerario(id),

    CONSTRAINT uq_reserva_idempotency
        UNIQUE (idempotency_key)
);


CREATE TABLE reserva_pasajero (
    reserva_id BIGINT NOT NULL,
    pasajero_id BIGINT NOT NULL,

    PRIMARY KEY (reserva_id, pasajero_id),

    CONSTRAINT fk_reserva_pasajero_reserva
        FOREIGN KEY (reserva_id)
        REFERENCES reserva(id),

    CONSTRAINT fk_reserva_pasajero_pasajero
        FOREIGN KEY (pasajero_id)
        REFERENCES pasajero(id)
);

CREATE INDEX idx_reserva_usuario
ON reserva(usuario_id);

CREATE INDEX idx_reserva_itinerario
ON reserva(itinerario_id);

CREATE INDEX idx_reserva_pasajero_pasajero
ON reserva_pasajero(pasajero_id);

CREATE INDEX idx_itinerario_segmento_segmento
ON itinerario_segmento(segmento_id);
````


#### `src/main/resources/db/migration/V2__currency_version_status_and_outbox.sql`


````sql
-- Extensiones necesarias que NO estaban en el DDL adjunto.
-- V1/V2 se aplican juntas sobre una base nueva. Si V1 ya tiene datos, definir
-- primero su moneda real; esta migración falla antes que inventar un precio/moneda.
ALTER TABLE itinerario ADD COLUMN moneda VARCHAR(3) NOT NULL;
ALTER TABLE itinerario ADD CONSTRAINT ck_itinerario_moneda CHECK (moneda ~ '^[A-Z]{3}$');

ALTER TABLE reserva ADD COLUMN estado VARCHAR(16) NOT NULL DEFAULT 'ACTIVA';
ALTER TABLE reserva ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE reserva ADD CONSTRAINT ck_reserva_estado CHECK (estado IN ('ACTIVA', 'CANCELADA'));
ALTER TABLE reserva ADD CONSTRAINT ck_reserva_version CHECK (version >= 0);

CREATE TABLE reservation_outbox (
    id UUID PRIMARY KEY,
    reserva_id BIGINT NOT NULL REFERENCES reserva(id),
    reserva_version BIGINT NOT NULL CHECK (reserva_version >= 0),
    tipo VARCHAR(16) NOT NULL CHECK (tipo IN ('CREATED', 'MODIFIED', 'CANCELLED')),
    payload JSONB NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_outbox_reserva_version UNIQUE (reserva_id, reserva_version)
);

CREATE INDEX idx_outbox_pending ON reservation_outbox(occurred_at, id)
    WHERE published_at IS NULL;
````


#### `src/test/resources/mockito-extensions/org.mockito.plugins.MockMaker`


````text
mock-maker-subclass
````

