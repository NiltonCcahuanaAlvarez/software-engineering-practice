> Documento histórico de la entrega del 27 de octubre de 2026. La configuración actual para Docker Desktop en Windows 11 se encuentra en README.md y scripts/docker-dev.ps1.

# 05 — Alineación del dominio y capa de persistencia

Entrega implementada. Las rutas son relativas a la raíz Maven Arquitectura-Software. Este documento incluye la lista por paquete y el contenido completo, sin fragmentos omitidos. Los archivos Java de la nueva estructura son nuevos; pom.xml, application.properties, README.md y .gitignore fueron modificados. compose.yaml, .env.example y las migraciones son nuevos. El bootstrap y Maven Wrapper existentes se conservan.

Validación: 41 pruebas unitarias/de arquitectura y 13 de integración con PostgreSQL 18.4, sin fallos. Docker no disponible: Compose no ejecutado. Ver README para alcance, decisiones, compatibilidad Flyway y ejecución.

## Archivos sustituidos o eliminados

- `src/main/java/com/example/reservations/domain/Reservation.java`
- `src/main/java/com/example/reservations/domain/ReservationEvent.java`
- `src/main/java/com/example/reservations/application/ReservationService.java`
- `src/main/java/com/example/reservations/application/ReservationNotFoundException.java`
- `src/main/java/com/example/reservations/application/VersionConflictException.java`
- `src/main/java/com/example/reservations/application/UnknownAirportException.java`
- `src/main/java/com/example/reservations/application/port/in/ReservationUseCases.java`
- `src/main/java/com/example/reservations/application/port/out/ReservationStore.java`
- `src/main/java/com/example/reservations/application/port/out/AirportCatalog.java`
- `src/main/java/com/example/reservations/application/port/out/NotificationGateway.java`
- `src/main/java/com/example/reservations/adapter/package-info.java`
- `src/main/java/com/example/reservations/domain/BookingDetails.java`
- `src/test/java/com/example/reservations/application/ReservationServiceTest.java`
- `src/test/java/com/example/reservations/domain/ReservationTest.java`
- `src/test/java/com/example/reservations/ReservationsApplicationTest.java`

## Configuración y documentación

- `.env.example`
- `.gitignore`
- `compose.yaml`
- `pom.xml`
- `README.md`

### .env.example

````text
DB_NAME=reservations
DB_USER=reservations
DB_PASSWORD=reservations_dev
DB_PORT=5433
# Spring usa DB_URL; Compose utiliza DB_PORT. Si cambia el puerto, ajustar ambos.
DB_URL=jdbc:postgresql://localhost:5433/reservations
AIRPORT_CODES=LIM,CUZ,AQP
````

### .gitignore

````text
target/
.tools/
.idea/
*.iml
.classpath
.project
.settings/

.env
````

### compose.yaml

````yaml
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

### pom.xml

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

### README.md

````markdown
# Reservas de vuelos — dominio 3FN y persistencia hexagonal

Java 21, Spring Boot 3.5.16, Maven, PostgreSQL, Spring Data JPA y Flyway. Importar `pom.xml` en el IDE.

## Cambios respecto al proyecto recibido

El código recibido estaba en `domain` y `application`, con `BookingDetails`, UUID y puertos sin implementaciones; no contenía un stub en memoria ni clases Vuelo/Asiento. Se reemplazó por la estructura solicitada:

```text
com.example.reservations
  domain.model              Usuario, Pasajero, Segmento, ItinerarioSegmento, Itinerario, Reserva
  domain.port.in            ReservationUseCases
  domain.port.out           ReservationStore, BookingCatalog, AirportCatalog, NotificationGateway
  domain.service            ReservationService
  domain.exception          Errores independientes del framework
  adapter.in.rest           Reservado; sin endpoints ni DTOs
  adapter.out.persistence   Entidades JPA, repositorios internos, mapper y adaptadores
  adapter.out.airport       Catálogo explícito configurable para desarrollo
  adapter.out.notification  Reservado para worker de envío
  config                    Composición de los casos de uso
```

Se conservaron las dependencias web/Actuator que ya estaban en el POM, pero el arranque está configurado sin servidor HTTP. No se agregó seguridad.

## PostgreSQL con Docker Compose

Requiere Docker con Compose; no necesita instalar PostgreSQL:

```powershell
docker compose up -d --wait
.\mvnw.cmd clean verify
.\mvnw.cmd spring-boot:run
```

La conexión por defecto es `jdbc:postgresql://localhost:5433/reservations`, usuario `reservations` y contraseña de desarrollo `reservations_dev`. Compose expone el puerto sólo en localhost. PostgreSQL 18 guarda sus datos en el volumen `postgres_data`, montado en `/var/lib/postgresql`.

`.env.example` documenta las variables. Compose lee `.env`; Spring Boot no lo carga automáticamente: para cambiar sus valores, configurar las variables de entorno en la terminal o el IDE. Si cambia `DB_PORT`, ajustar también `DB_URL`.

```powershell
$env:AIRPORT_CODES='LIM,CUZ,AQP'
$env:DB_URL='jdbc:postgresql://localhost:5433/reservations'
$env:DB_USER='reservations'
$env:DB_PASSWORD='reservations_dev'
.\mvnw.cmd spring-boot:run
```

El catálogo de aeropuertos vacío rechaza todos los códigos. En producción se debe proporcionar un bean `AirportCatalog` que consulte el maestro real o un proveedor externo; el catálogo configurable es explícitamente de desarrollo.

El contexto aplica Flyway y ejecuta `ddl-auto=validate`. Arranca los beans de persistencia y casos de uso y termina normalmente al no tener servidor web ni worker. No hay datos maestros inventados ni un endpoint para cargarlos: deben existir antes de reservar.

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

No se expone `findAll()` en los puertos. La búsqueda de pasajeros sólo recibe IDs de la reserva. Para futuros listados de hasta 100k registros se debe añadir paginación por IDs y luego cargar asociaciones; no paginar un join-fetch de colecciones. La configuración falla explícitamente si se intenta esa paginación en memoria. El pool de 10 conexiones es una base configurable, no una prueba de capacidad para 100k registros ni una garantía de rendimiento.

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

Se verifican migraciones, validación Hibernate, relaciones compartidas, orden, restricciones, conflictos concurrentes reales, versión al cambiar pasajeros, rollback de altas/actualizaciones si falla la outbox y consultas acotadas. Las pruebas de arquitectura impiden importar JPA o adaptadores desde el dominio y utilizar entidades JPA fuera de persistencia.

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
- Docker no está disponible aquí: el arranque de Compose y la ruta automática de Testcontainers no se ejecutaron. La suite de integración sí se ejecutó con PostgreSQL real mediante TEST_DATABASE_URL.
- Flyway 11.7.2, gestionado por Spring Boot, emite un aviso de que su versión declara compatibilidad probada hasta PostgreSQL 17. Las migraciones y pruebas sobre PostgreSQL 18.4 finalizaron correctamente; el aviso permanece visible.

El documento `docs/05-alineacion-dominio-persistencia.md` contiene el inventario agrupado y el contenido completo de los archivos entregados.
````

## Paquete com.example.reservations.adapter.in.rest

- `src/main/java/com/example/reservations/adapter/in/rest/package-info.java`

### src/main/java/com/example/reservations/adapter/in/rest/package-info.java

````java
/** Reservado para futuros endpoints; no hay DTOs REST en esta etapa. */
package com.example.reservations.adapter.in.rest;
````

## Paquete com.example.reservations.adapter.out.airport

- `src/main/java/com/example/reservations/adapter/out/airport/ConfiguredAirportCatalog.java`

### src/main/java/com/example/reservations/adapter/out/airport/ConfiguredAirportCatalog.java

````java
package com.example.reservations.adapter.out.airport;
import com.example.reservations.domain.port.out.AirportCatalog;
import java.util.Set;
/** Catálogo explícito para desarrollo; vacío rechaza todo, no inventa aeropuertos. */
public final class ConfiguredAirportCatalog implements AirportCatalog {
    private final Set<String> codes;
    public ConfiguredAirportCatalog(Set<String> codes) { this.codes = Set.copyOf(codes); }
    @Override public boolean exists(String airportCode) { return codes.contains(airportCode); }
}
````

## Paquete com.example.reservations.adapter.out.notification

- `src/main/java/com/example/reservations/adapter/out/notification/package-info.java`

### src/main/java/com/example/reservations/adapter/out/notification/package-info.java

````java
/** Worker de entrega pendiente; la persistencia ya registra eventos en outbox. */
package com.example.reservations.adapter.out.notification;
````

## Paquete com.example.reservations.adapter.out.persistence

- `src/main/java/com/example/reservations/adapter/out/persistence/BookingCatalogPersistenceAdapter.java`
- `src/main/java/com/example/reservations/adapter/out/persistence/ItinerarioJpa.java`
- `src/main/java/com/example/reservations/adapter/out/persistence/ItinerarioRepository.java`
- `src/main/java/com/example/reservations/adapter/out/persistence/ItinerarioSegmentoId.java`
- `src/main/java/com/example/reservations/adapter/out/persistence/ItinerarioSegmentoJpa.java`
- `src/main/java/com/example/reservations/adapter/out/persistence/OutboxJpa.java`
- `src/main/java/com/example/reservations/adapter/out/persistence/PasajeroJpa.java`
- `src/main/java/com/example/reservations/adapter/out/persistence/PasajeroRepository.java`
- `src/main/java/com/example/reservations/adapter/out/persistence/PersistenceMapper.java`
- `src/main/java/com/example/reservations/adapter/out/persistence/ReservaJpa.java`
- `src/main/java/com/example/reservations/adapter/out/persistence/ReservaRepository.java`
- `src/main/java/com/example/reservations/adapter/out/persistence/ReservationPersistenceAdapter.java`
- `src/main/java/com/example/reservations/adapter/out/persistence/SegmentoJpa.java`
- `src/main/java/com/example/reservations/adapter/out/persistence/UsuarioJpa.java`
- `src/main/java/com/example/reservations/adapter/out/persistence/UsuarioRepository.java`

### src/main/java/com/example/reservations/adapter/out/persistence/BookingCatalogPersistenceAdapter.java

````java
package com.example.reservations.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import com.example.reservations.domain.port.out.BookingCatalog;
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

### src/main/java/com/example/reservations/adapter/out/persistence/ItinerarioJpa.java

````java
package com.example.reservations.adapter.out.persistence;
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

### src/main/java/com/example/reservations/adapter/out/persistence/ItinerarioRepository.java

````java
package com.example.reservations.adapter.out.persistence;
import org.springframework.data.jpa.repository.JpaRepository;
interface ItinerarioRepository extends JpaRepository<ItinerarioJpa, Long> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"segmentos", "segmentos.segmento"})
    java.util.Optional<ItinerarioJpa> findWithSegmentosById(Long id);
}
````

### src/main/java/com/example/reservations/adapter/out/persistence/ItinerarioSegmentoId.java

````java
package com.example.reservations.adapter.out.persistence;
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

### src/main/java/com/example/reservations/adapter/out/persistence/ItinerarioSegmentoJpa.java

````java
package com.example.reservations.adapter.out.persistence;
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

### src/main/java/com/example/reservations/adapter/out/persistence/OutboxJpa.java

````java
package com.example.reservations.adapter.out.persistence;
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

### src/main/java/com/example/reservations/adapter/out/persistence/PasajeroJpa.java

````java
package com.example.reservations.adapter.out.persistence;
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

### src/main/java/com/example/reservations/adapter/out/persistence/PasajeroRepository.java

````java
package com.example.reservations.adapter.out.persistence;
import org.springframework.data.jpa.repository.JpaRepository;
interface PasajeroRepository extends JpaRepository<PasajeroJpa, Long> {
}
````

### src/main/java/com/example/reservations/adapter/out/persistence/PersistenceMapper.java

````java
package com.example.reservations.adapter.out.persistence;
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

### src/main/java/com/example/reservations/adapter/out/persistence/ReservaJpa.java

````java
package com.example.reservations.adapter.out.persistence;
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

### src/main/java/com/example/reservations/adapter/out/persistence/ReservaRepository.java

````java
package com.example.reservations.adapter.out.persistence;
import org.springframework.data.jpa.repository.JpaRepository;
interface ReservaRepository extends JpaRepository<ReservaJpa, Long> {
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"usuario", "itinerario", "pasajeros"})
    java.util.Optional<ReservaJpa> findDetailedById(Long id);
}
````

### src/main/java/com/example/reservations/adapter/out/persistence/ReservationPersistenceAdapter.java

````java
package com.example.reservations.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import com.example.reservations.domain.exception.*;
import com.example.reservations.domain.port.out.ReservationStore;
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

### src/main/java/com/example/reservations/adapter/out/persistence/SegmentoJpa.java

````java
package com.example.reservations.adapter.out.persistence;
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

### src/main/java/com/example/reservations/adapter/out/persistence/UsuarioJpa.java

````java
package com.example.reservations.adapter.out.persistence;
import jakarta.persistence.*;
@Entity @Table(name = "usuario")
public class UsuarioJpa {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;
    protected UsuarioJpa() {}
    public Long getId() { return id; }
}
````

### src/main/java/com/example/reservations/adapter/out/persistence/UsuarioRepository.java

````java
package com.example.reservations.adapter.out.persistence;
import org.springframework.data.jpa.repository.JpaRepository;
interface UsuarioRepository extends JpaRepository<UsuarioJpa, Long> {
}
````

## Paquete com.example.reservations.config

- `src/main/java/com/example/reservations/config/ReservationConfiguration.java`

### src/main/java/com/example/reservations/config/ReservationConfiguration.java

````java
package com.example.reservations.config;
import com.example.reservations.adapter.out.airport.ConfiguredAirportCatalog;
import com.example.reservations.domain.port.in.ReservationUseCases;
import com.example.reservations.domain.port.out.*;
import com.example.reservations.domain.service.ReservationService;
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
    ReservationUseCases reservationUseCases(ReservationStore store, BookingCatalog catalog,
                                           AirportCatalog airports, Clock clock) {
        return new ReservationService(store, catalog, airports, clock);
    }
}
````

## Paquete com.example.reservations.domain.exception

- `src/main/java/com/example/reservations/domain/exception/DuplicateReservationException.java`
- `src/main/java/com/example/reservations/domain/exception/PersistenceException.java`
- `src/main/java/com/example/reservations/domain/exception/ReferenceNotFoundException.java`
- `src/main/java/com/example/reservations/domain/exception/ReservationNotFoundException.java`
- `src/main/java/com/example/reservations/domain/exception/UnknownAirportException.java`
- `src/main/java/com/example/reservations/domain/exception/VersionConflictException.java`

### src/main/java/com/example/reservations/domain/exception/DuplicateReservationException.java

````java
package com.example.reservations.domain.exception;
public class DuplicateReservationException extends RuntimeException {
    public DuplicateReservationException() { super("La clave de idempotencia ya pertenece a una reserva"); }
}
````

### src/main/java/com/example/reservations/domain/exception/PersistenceException.java

````java
package com.example.reservations.domain.exception;
public class PersistenceException extends RuntimeException {
    public PersistenceException(Throwable cause) { super("No se pudo completar la operación de persistencia", cause); }
}
````

### src/main/java/com/example/reservations/domain/exception/ReferenceNotFoundException.java

````java
package com.example.reservations.domain.exception;
public class ReferenceNotFoundException extends RuntimeException {
    public ReferenceNotFoundException(String type, Object id) { super("Referencia inexistente: " + type + " " + id); }
}
````

### src/main/java/com/example/reservations/domain/exception/ReservationNotFoundException.java

````java
package com.example.reservations.domain.exception;
public class ReservationNotFoundException extends RuntimeException {
    public ReservationNotFoundException(Long id) { super("Reserva no encontrada: " + id); }
}
````

### src/main/java/com/example/reservations/domain/exception/UnknownAirportException.java

````java
package com.example.reservations.domain.exception;
public class UnknownAirportException extends RuntimeException {
    public UnknownAirportException(String code) { super("Aeropuerto inexistente: " + code); }
}
````

### src/main/java/com/example/reservations/domain/exception/VersionConflictException.java

````java
package com.example.reservations.domain.exception;
public class VersionConflictException extends RuntimeException {
    public VersionConflictException() { super("La reserva fue modificada por otra operación"); }
}
````

## Paquete com.example.reservations.domain.model

- `src/main/java/com/example/reservations/domain/model/DatosReserva.java`
- `src/main/java/com/example/reservations/domain/model/Itinerario.java`
- `src/main/java/com/example/reservations/domain/model/ItinerarioSegmento.java`
- `src/main/java/com/example/reservations/domain/model/Pasajero.java`
- `src/main/java/com/example/reservations/domain/model/Reglas.java`
- `src/main/java/com/example/reservations/domain/model/Reserva.java`
- `src/main/java/com/example/reservations/domain/model/ReservationEvent.java`
- `src/main/java/com/example/reservations/domain/model/Segmento.java`
- `src/main/java/com/example/reservations/domain/model/Usuario.java`

### src/main/java/com/example/reservations/domain/model/DatosReserva.java

````java
package com.example.reservations.domain.model;
import java.util.*;
/** Comando de aplicación; no es un DTO de exposición REST. */
public record DatosReserva(Long usuarioId, Long itinerarioId, Set<Long> pasajeroIds) {
    public DatosReserva {
        Reglas.id(usuarioId);
        Reglas.id(itinerarioId);
        pasajeroIds = Set.copyOf(Objects.requireNonNull(pasajeroIds, "pasajeroIds"));
        if (pasajeroIds.isEmpty()) throw new IllegalArgumentException("Reserva sin pasajeros");
        pasajeroIds.forEach(Reglas::id);
    }
}
````

### src/main/java/com/example/reservations/domain/model/Itinerario.java

````java
package com.example.reservations.domain.model;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
public record Itinerario(Long id, BigDecimal precio, String moneda, List<ItinerarioSegmento> segmentos) {
    public Itinerario {
        Reglas.id(id);
        precio = Objects.requireNonNull(precio, "precio").setScale(2, RoundingMode.UNNECESSARY);
        if (precio.signum() < 0 || precio.precision() > 12) throw new IllegalArgumentException("Precio fuera de NUMERIC(12,2)");
        if (!Objects.requireNonNull(moneda, "moneda").matches("[A-Z]{3}"))
            throw new IllegalArgumentException("Moneda debe tener tres letras mayúsculas");
        segmentos = List.copyOf(Objects.requireNonNull(segmentos, "segmentos")).stream()
                .sorted(Comparator.comparingInt(ItinerarioSegmento::orden)).toList();
        if (segmentos.isEmpty()) throw new IllegalArgumentException("Itinerario sin segmentos");
        Set<Long> ids = new HashSet<>();
        Set<Integer> ordenes = new HashSet<>();
        for (ItinerarioSegmento tramo : segmentos) {
            if (!ids.add(tramo.segmento().id()) || !ordenes.add(tramo.orden()))
                throw new IllegalArgumentException("Segmento u orden duplicado");
        }
    }
}
````

### src/main/java/com/example/reservations/domain/model/ItinerarioSegmento.java

````java
package com.example.reservations.domain.model;
import java.util.Objects;
public record ItinerarioSegmento(Segmento segmento, int orden) {
    public ItinerarioSegmento {
        Objects.requireNonNull(segmento, "segmento");
        if (orden <= 0) throw new IllegalArgumentException("Orden debe ser positivo");
    }
}
````

### src/main/java/com/example/reservations/domain/model/Pasajero.java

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

### src/main/java/com/example/reservations/domain/model/Reglas.java

````java
package com.example.reservations.domain.model;
import java.util.Objects;
final class Reglas {
    private Reglas() {}
    static Long id(Long id) {
        if (Objects.requireNonNull(id, "id") <= 0) throw new IllegalArgumentException("El identificador debe ser positivo");
        return id;
    }
    static String texto(String valor, int max) {
        Objects.requireNonNull(valor, "texto");
        if (valor.isBlank() || valor.length() > max) throw new IllegalArgumentException("Texto vacío o demasiado largo");
        return valor;
    }
}
````

### src/main/java/com/example/reservations/domain/model/Reserva.java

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
            throw new IllegalArgumentException("Pasajeros vacíos o duplicados");
        Reglas.texto(idempotencyKey, 100);
        Objects.requireNonNull(estado, "estado");
        if (version < 0 || (id == null && (version != 0 || estado != Estado.ACTIVA)))
            throw new IllegalArgumentException("Estado o versión inválidos");
    }
    public static Reserva crear(Usuario usuario, Itinerario itinerario, List<Pasajero> pasajeros, String key) {
        return new Reserva(null, usuario, itinerario, pasajeros, key, Estado.ACTIVA, 0);
    }
    public Reserva modificar(Usuario usuario, Itinerario itinerario, List<Pasajero> pasajeros) {
        if (estado == Estado.CANCELADA) throw new IllegalStateException("Reserva cancelada");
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

### src/main/java/com/example/reservations/domain/model/ReservationEvent.java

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

### src/main/java/com/example/reservations/domain/model/Segmento.java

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
        if (origen.equals(destino)) throw new IllegalArgumentException("Origen y destino deben ser distintos");
    }
}
````

### src/main/java/com/example/reservations/domain/model/Usuario.java

````java
package com.example.reservations.domain.model;
public record Usuario(Long id) { public Usuario { Reglas.id(id); } }
````

## Paquete com.example.reservations.domain.port.in

- `src/main/java/com/example/reservations/domain/port/in/ReservationUseCases.java`

### src/main/java/com/example/reservations/domain/port/in/ReservationUseCases.java

````java
package com.example.reservations.domain.port.in;
import com.example.reservations.domain.model.*;
public interface ReservationUseCases {
    Reserva create(DatosReserva datos, String idempotencyKey);
    Reserva find(Long id);
    Reserva modify(Long id, long expectedVersion, DatosReserva datos);
    Reserva cancel(Long id, long expectedVersion);
}
````

## Paquete com.example.reservations.domain.port.out

- `src/main/java/com/example/reservations/domain/port/out/AirportCatalog.java`
- `src/main/java/com/example/reservations/domain/port/out/BookingCatalog.java`
- `src/main/java/com/example/reservations/domain/port/out/NotificationGateway.java`
- `src/main/java/com/example/reservations/domain/port/out/ReservationStore.java`

### src/main/java/com/example/reservations/domain/port/out/AirportCatalog.java

````java
package com.example.reservations.domain.port.out;
public interface AirportCatalog { boolean exists(String airportCode); }
````

### src/main/java/com/example/reservations/domain/port/out/BookingCatalog.java

````java
package com.example.reservations.domain.port.out;
import com.example.reservations.domain.model.*;
import java.util.*;
/** Lee referencias existentes; reservar no crea ni sobrescribe datos maestros compartidos. */
public interface BookingCatalog {
    Optional<Usuario> findUsuario(Long id);
    Optional<Itinerario> findItinerario(Long id);
    List<Pasajero> findPasajeros(Set<Long> ids);
}
````

### src/main/java/com/example/reservations/domain/port/out/NotificationGateway.java

````java
package com.example.reservations.domain.port.out;
import com.example.reservations.domain.model.ReservationEvent;
/** Punto de extensión para el futuro worker outbox. */
public interface NotificationGateway { void notify(ReservationEvent event); }
````

### src/main/java/com/example/reservations/domain/port/out/ReservationStore.java

````java
package com.example.reservations.domain.port.out;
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

## Paquete com.example.reservations.domain.service

- `src/main/java/com/example/reservations/domain/service/ReservationService.java`

### src/main/java/com/example/reservations/domain/service/ReservationService.java

````java
package com.example.reservations.domain.service;
import com.example.reservations.domain.model.*;
import com.example.reservations.domain.port.in.ReservationUseCases;
import com.example.reservations.domain.port.out.*;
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
        if (actual.estado() == Reserva.Estado.CANCELADA) throw new IllegalStateException("Reserva cancelada");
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

## Pruebas: src/test/java/com/example/reservations

- `src/test/java/com/example/reservations/ArchitectureTest.java`
- `src/test/java/com/example/reservations/TestFixtures.java`

### src/test/java/com/example/reservations/ArchitectureTest.java

````java
package com.example.reservations;
import com.tngtech.archunit.junit.*;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
@AnalyzeClasses(packages = "com.example.reservations", importOptions = com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {
    @ArchTest static final ArchRule domain_is_pure = noClasses().that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "org.springframework..", "..adapter..", "..config..");
    @ArchTest static final ArchRule jpa_does_not_escape = noClasses().that().resideOutsideOfPackage("..adapter.out.persistence..")
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "..adapter.out.persistence..");
}
````

### src/test/java/com/example/reservations/TestFixtures.java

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

## Pruebas: src/test/java/com/example/reservations/adapter/out/airport

- `src/test/java/com/example/reservations/adapter/out/airport/ConfiguredAirportCatalogTest.java`

### src/test/java/com/example/reservations/adapter/out/airport/ConfiguredAirportCatalogTest.java

````java
package com.example.reservations.adapter.out.airport;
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

## Pruebas: src/test/java/com/example/reservations/adapter/out/persistence

- `src/test/java/com/example/reservations/adapter/out/persistence/PersistenceMapperTest.java`
- `src/test/java/com/example/reservations/adapter/out/persistence/PostgresPersistenceIT.java`
- `src/test/java/com/example/reservations/adapter/out/persistence/ReservationPersistenceAdapterTest.java`

### src/test/java/com/example/reservations/adapter/out/persistence/PersistenceMapperTest.java

````java
package com.example.reservations.adapter.out.persistence;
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

### src/test/java/com/example/reservations/adapter/out/persistence/PostgresPersistenceIT.java

````java
package com.example.reservations.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import com.example.reservations.domain.exception.*;
import com.example.reservations.domain.port.in.ReservationUseCases;
import com.example.reservations.domain.port.out.*;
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

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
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

### src/test/java/com/example/reservations/adapter/out/persistence/ReservationPersistenceAdapterTest.java

````java
package com.example.reservations.adapter.out.persistence;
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

## Pruebas: src/test/java/com/example/reservations/config

- `src/test/java/com/example/reservations/config/ReservationConfigurationTest.java`

### src/test/java/com/example/reservations/config/ReservationConfigurationTest.java

````java
package com.example.reservations.config;
import com.example.reservations.domain.port.in.ReservationUseCases;
import com.example.reservations.domain.port.out.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import java.time.Clock;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;
class ReservationConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ReservationConfiguration.class)
            .withBean(ReservationStore.class, () -> mock(ReservationStore.class))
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

## Pruebas: src/test/java/com/example/reservations/domain/model

- `src/test/java/com/example/reservations/domain/model/ModelTest.java`

### src/test/java/com/example/reservations/domain/model/ModelTest.java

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

## Pruebas: src/test/java/com/example/reservations/domain/service

- `src/test/java/com/example/reservations/domain/service/ReservationServiceTest.java`

### src/test/java/com/example/reservations/domain/service/ReservationServiceTest.java

````java
package com.example.reservations.domain.service;
import com.example.reservations.domain.model.*;
import com.example.reservations.domain.port.out.*;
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

## Pruebas: src/test/resources/mockito-extensions

- `src/test/resources/mockito-extensions/org.mockito.plugins.MockMaker`

### src/test/resources/mockito-extensions/org.mockito.plugins.MockMaker

````text
mock-maker-subclass
````

## Recursos y migraciones

- `src/main/resources/application.properties`
- `src/main/resources/db/migration/V1__normalized_booking_model.sql`
- `src/main/resources/db/migration/V2__currency_version_status_and_outbox.sql`

### src/main/resources/application.properties

````properties
spring.application.name=flight-reservations
spring.main.web-application-type=none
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

### src/main/resources/db/migration/V1__normalized_booking_model.sql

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

### src/main/resources/db/migration/V2__currency_version_status_and_outbox.sql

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



