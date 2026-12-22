# Reservas de vuelos — API HTTP y arquitectura hexagonal

Java 21, Spring Boot 3.5.16, Maven, PostgreSQL, Spring Data JPA y Flyway. Importar `pom.xml` en el IDE.

La entrega actual de seguridad está en [docs/12-remediacion-seguridad.md](12-remediacion-seguridad.md), con matriz, fuentes completas y verificaciones; decisiones en [ADR 0012](adr/0012-jwt-ownership-and-security-boundaries.md). Las secciones anteriores describen el historial: cualquier referencia antigua a acceso sin seguridad queda sustituida por esta etapa.

## Seguridad — etapa 12

### Abrir Swagger en desarrollo local

Detener la instancia anterior y ejecutar desde la raíz del proyecto:

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local"
```

En IntelliJ, establecer `local` en **Run → Edit Configurations → Active profiles** (o añadir `--spring.profiles.active=local` en Program arguments) y reiniciar. Abrir http://localhost:8080/swagger-ui/index.html. El perfil local permite GET/HEAD de Swagger y OpenAPI sin token y escucha en 127.0.0.1. Las reservas y las métricas siguen protegidas. Para ejecutar operaciones desde Swagger se necesita un JWT real válido y la vinculación de usuario correspondiente; abrir la documentación no concede acceso a reservas.

Sin el perfil local, la documentación mantiene el requisito `operations:read`. Si también está activo `prod`, no se aplica la excepción local. Las pruebas `LocalDocumentationSecurityTest` y `ProductionDocumentationSecurityTest` verifican esta separación. Esta excepción sustituye únicamente el requisito de autenticación de documentación local descrito en la entrega original.

Validación del 9 de noviembre de 2026 (tras la remediación de la etapa 23): **BUILD SUCCESS**, 383 pruebas unitarias/de arquitectura y 67 de integración, sin fallos, errores ni omisiones. PostgreSQL, Redis y RabbitMQ reales en Docker Desktop; JWT de prueba firmados con claves efímeras exclusivamente en tests. OpenAPI 3.0.3, versión del contrato 1.4.0, validado y comparado íntegramente con el runtime.

### Resiliencia (etapas 16–18)

Circuit breakers (catálogo, Redis, broker), reintentos acotados del `GET` del catálogo, dato viejo y copia local como fallbacks declarados (métrica + log + cabecera `X-Degraded`), plazo por petición, claves JWKS acotadas, replay idempotente y apagado ordenado. Diseño: [docs/16](16-resiliencia.md); auditoría: [docs/17](17-auditoria-resiliencia.md); implementación, tablas finales y cómo abrir y cerrar el circuito a mano con un `api-catalog` en Docker: [docs/18](18-implementacion-resiliencia.md). Métricas en `/actuator/prometheus` (scope `operations:read`) y reglas de alerta en [docs/ops/resilience-alerts.yml](ops/resilience-alerts.yml). Todos los umbrales están en `application.properties` con el motivo de cada número; ninguno proviene de una medición real.

### Observabilidad (etapa 19)

Esquema de logs JSON (ECS nativo de Spring Boot, sin dependencias nuevas), niveles, política de datos sensibles, catálogo de métricas, decisión sobre trazas (todavía no), alertas y perfiles de `compose.yaml` para verlos: [docs/19](19-observabilidad.md). **Implementado**: perfiles `observability` (Prometheus y Grafana) y `observability-logs` (Loki y Alloy) en `compose.yaml`, puerto de gestión `9090` (sólo local por omisión), tableros en `ops/`, alertas en `docs/ops/observability-alerts.yml`.

Las reservas requieren `Authorization: Bearer <token>` válido. Lecturas: scope `reservations:read`; escrituras: `reservations:write`. Swagger, OpenAPI runtime y métricas requieren `operations:read`; este scope no permite acceder a reservas ajenas. Sólo health mínimo es anónimo. Sin proveedor configurado, health puede responder UP y las reservas responden 401: no se habilitan tokens falsos ni un bypass local.

Para conectar un IdP real, configurar conjuntamente `OIDC_ISSUER`, `OIDC_AUDIENCE` y `OIDC_JWK_SET_URI` con los valores acordados (URLs HTTPS). Se validan firma RS256, emisor, audiencia, subject y expiración. Aprovisionar de forma administrativa y verificada `identity_binding(issuer, subject, usuario_id, enabled)` y `usuario_pasajero_permiso(usuario_id, pasajero_id)` después de Flyway V3. No se crean asociaciones automáticas ni endpoints de administración. Un token válido sin vinculación habilitada recibe 403. Las reservas ajenas y las inexistentes responden el mismo 404; el listado siempre se limita al usuario autenticado.

POST/PUT admiten como máximo 9 pasajeros. El body está acotado a 64 KiB y existen límites locales de solicitudes/concurrencia, configurables con `reservations.security.requests-per-minute`, `max-concurrent` y `max-body-bytes`. Los nuevos estados 401/403/413/429 y headers están reflejados en el YAML. No hay caché de pasajeros, reservas ni pagos. La outbox guarda metadatos y cada escritura registra auditoría transaccional.

El perfil `prod` exige `DB_URL` con TLS verify-full, `DB_USER`, `DB_PASSWORD`, `DB_MIGRATION_USER`, `DB_MIGRATION_PASSWORD`, `TLS_KEYSTORE` y `TLS_KEYSTORE_PASSWORD`. Revisar los nombres exactos en `application-prod.properties` antes de desplegar. Usa roles distintos y la plantilla DBA `scripts/runtime-role-grants.sql`; la cuenta runtime no puede alterar la auditoría ni crear objetos. No guardar valores reales en el repositorio. Swagger está deshabilitado por defecto en prod; habilitarlo expresamente con `API_DOCS_ENABLED=true` sigue exigiendo autenticación.

**Pendiente antes de producción:** IdP y aprovisionamiento real de identidades/permisos, certificados, roles PostgreSQL, cifrado de volúmenes/WAL/backups y colector de auditoría protegido. Los campos de pasajeros no están cifrados por la aplicación. Los límites por instancia no sustituyen un gateway distribuido. El cliente externo conserva la restricción de no configurar timeouts ni reintentos; el riesgo de llamadas colgadas permanece. No se contactaron proveedores externos reales.

```powershell
# Pruebas unitarias y arquitectura
.\mvnw.cmd clean verify
# Suite completa con PostgreSQL y Redis locales en Docker Desktop
.\scripts\docker-dev.ps1 Test -MavenRepository .tools/repository
```

La entrega HTTP histórica está en [docs/07-adaptador-http.md](07-adaptador-http.md), el cliente externo en [docs/08-adaptador-rest-externo.md](08-adaptador-rest-externo.md) y la caché en [docs/10-cache.md](10-cache.md).

## Caché y lecturas condicionales — etapa 10

Validación del 2 de noviembre de 2026: **BUILD SUCCESS**, 126 pruebas unitarias/de arquitectura y 21 de integración, sin fallos, errores ni omisiones. Se verificaron PostgreSQL y Redis reales en Docker, startup con Redis inaccesible, métricas, 304 y equivalencia completa del OpenAPI 1.2.0 generado.

El proveedor externo sigue desactivado por defecto. Cuando se habilita, `CachingAirportCatalog` consulta primero la caché; un hit evita llamar a la API. Sólo guarda códigos de aeropuerto y booleanos. TTL positivo: cinco minutos; negativo: treinta segundos. Capacidad: 1000 códigos, configurable hasta 10000. Esta política sustituye la política remote-first histórica de la etapa 08.

El backend por defecto es memoria local acotada con LRU. Redis compartido es opt-in mediante `AIRPORT_CACHE_REDIS_ENABLED=true`; configurar `spring.data.redis.host`, `port`, `username`, `password` y `ssl.enabled` externamente. No se requiere Redis para iniciar o ejecutar las pruebas unitarias. Si Redis está habilitado y falla, se va al origen; el error de caché no se propaga al cliente. Los presupuestos de 250 ms de Redis no modifican el cliente HTTP del catálogo, que continúa sin timeouts configurados ni reintentos.

`reservations.airport-cache.positive-ttl`, `negative-ttl`, `capacity` y `namespace` controlan los límites. Cambiar namespace al cambiar de proveedor o alcance de credenciales; todas las instancias que comparten catálogo deben usar los mismos límites y namespace. Las propiedades antiguas `reservations.airport-provider.cache-ttl/cache-capacity` pertenecen a la implementación histórica; la política actual se configura con `reservations.airport-cache.*`.

GET individual y listado aceptan `If-None-Match` y pueden responder 304 sin cuerpo. Siempre leen datos actuales en PostgreSQL. Reservas, pasajeros, pagos, páginas, versiones y claves de idempotencia **no se cachean**. Todos los endpoints de reservas y errores usan `Cache-Control: no-store`, incluido 304. El ahorro de 304 es de payload, no de SQL ni una autorización para almacenar datos sensibles. PUT/DELETE conservan lectura fresca, If-Match y locking optimista.

Métricas: `/actuator/metrics/reservations.cache.hits`, `.misses`, `.errors`, `.size`, `.evictions` e `.invalidations`. No incluyen códigos ni datos personales como tags. El tamaño Redis es la última observación, no una consulta remota por cada lectura de métricas. Con el proveedor desactivado no hay llamadas remotas ni tráfico por la caché; los contadores pueden permanecer en cero.

```powershell
# Pruebas sin Redis ni PostgreSQL
.\mvnw.cmd clean verify

# Pruebas completas: PostgreSQL y Redis locales en Docker
.\scripts\docker-dev.ps1 Test

# Redis local opcional para desarrollo (no habilita el proveedor externo)
docker --context desktop-linux compose --profile cache up -d --wait redis
```

Redis de desarrollo se publica sólo en `127.0.0.1:6380`, sin persistencia y con maxmemory de 8 MiB. Para usarlo en la aplicación, además de activar la caché Redis, configurar `spring.data.redis.port=6380`. El script Test pasa ese puerto a las pruebas y no cambia la configuración productiva. Los tests de integración borran únicamente sus namespaces aleatorios, nunca hacen FLUSHDB. El proveedor administrado, credenciales y cuotas siguen pendientes; no se contactó un servicio Redis externo real.

## Cliente de ciudades externo — historial de etapa 08

Validación del 2 de noviembre de 2026: **BUILD SUCCESS**, 112 pruebas unitarias/de arquitectura y 17 de integración contra PostgreSQL en Docker; cero fallos, errores u omisiones. También pasó la comparación del OpenAPI público existente con el runtime.

Se añadió `CityLookupClient` con implementación REST y el decorador `RemoteFirstAirportCatalog`, que respeta el puerto `AirportCatalog` existente. Está **desactivado por defecto**: todavía no hay proveedor, URL ni credenciales reales. Las pruebas sólo usan simulaciones y un servidor HTTP local.

En la etapa 08 se consultaba primero la API y la caché era un respaldo técnico. La etapa 10 sustituye esa política por cache-first para ahorrar consultas: un 200 sin resultados observado en un miss significa ciudad inexistente. Los errores 4xx/5xx siguen diferenciados y no se cachean; un fallo del origen en un miss devuelve ProblemDetail 503. Los 4xx técnicos no se trasladan como un 400 del consumidor.

No se configuran timeouts ni se realizan reintentos. Se limitan las llamadas simultáneas sin espera y se deshabilitan redirecciones del transporte. Esto contiene el impacto, pero una llamada que no responde puede seguir bloqueada: no se garantiza disponibilidad total sin un límite de duración. GET, listado y cancelación siguen independientes del catálogo externo. Consulta el documento de etapa 08 antes de integrar un proveedor real.

Validación del 1 de noviembre de 2026: `docker-dev.ps1 Test -MavenRepository .tools/repository` terminó en **BUILD SUCCESS**, con 72 pruebas unitarias/de arquitectura y 17 de integración, sin fallos, errores ni omisiones. Se usó PostgreSQL 18.6 en Docker Desktop, HTTP real en puerto aleatorio y comparación completa del contrato runtime con el YAML. También se verificaron Swagger UI en 8080 y la validez OpenAPI 3.0.3 del documento y sus ejemplos. Permanece el aviso de Flyway sobre PostgreSQL 18 descrito en el historial; no impidió la validación.

## API implementada — etapa 07

La especificación está en [docs/api/openapi.yaml](api/openapi.yaml), en OpenAPI 3.0.3. Los cinco endpoints están implementados mediante DTOs propios, validación declarativa, mappers y errores `ProblemDetail`. La propiedad de una reserva no es editable. Springdoc genera automáticamente el contrato desde controllers y esquemas; la integración compara el documento completo del runtime con el YAML versionado, ignorando solamente el orden de las propiedades de objetos.

| Método | Ruta | Resultado |
| --- | --- | --- |
| POST | `/api/v1/reservas` | 201, Location y ETag; requiere Idempotency-Key |
| GET | `/api/v1/reservas/{reservaId}` | 200 y ETag; 404 si no existe |
| GET | `/api/v1/reservas` | 200, items y siguienteCursor; filtros usuarioId/estado, limite 1..100 |
| PUT | `/api/v1/reservas/{reservaId}` | 200 y ETag; reemplaza itinerarioId/pasajeroIds; requiere If-Match |
| DELETE | `/api/v1/reservas/{reservaId}` | 200 y ETag; cancelación lógica; requiere If-Match |

Tras ejecutar `docker-dev.ps1 Run` (que activa el perfil `local`; las reservas siguen exigiendo un JWT válido), abrir [Swagger UI](http://localhost:8080/swagger-ui/index.html), [OpenAPI JSON](http://localhost:8080/v3/api-docs) o [OpenAPI YAML](http://localhost:8080/v3/api-docs.yaml). `PORT` permite cambiar 8080. No se expone un endpoint de confirmación porque no existe en el contrato ni en los casos de uso del repositorio recibido.

El contrato pasa de 1.0.0 a 1.1.0 para incorporar los requisitos explícitos de esta etapa: `revisionEsperada` del cuerpo/query se sustituye por `If-Match`, y los errores anteriores por ProblemDetail (`type`, `title`, `status`, `detail`, `instance`, `codigo` y detalles opcionales). Son cambios incompatibles para clientes del documento de diseño anterior. Los IDs se transportan como cadenas; esta implementación admite enteros positivos decimales canónicos representables en Long. Los importes y la revisión también son cadenas; las fechas de vuelo son ISO-8601 UTC.

Copiar íntegramente el ETag recibido, incluyendo comillas, al header If-Match. Su hash cubre el DTO completo y la identidad del recurso. Headers faltantes o inválidos producen 400. ETag desactualizado produce **409 por requisito contractual**, en lugar del 412 habitual de HTTP. No se admiten tags débiles, comodines ni listas. La versión leída después de validar el tag se entrega al caso de uso y al locking de la base. Si otro escritor gana durante la operación, también se devuelve 409. Una reserva cancelada permanece consultable; repetir DELETE con su ETag vigente no crea otro evento.

La clave de idempotencia la genera el cliente y es única por usuario. **Repetir la misma solicitud con la misma clave devuelve la misma reserva** (mismo `Location` y ETag; sin llamar al catálogo, sin escribir y sin emitir otro evento), de modo que un cliente que perdió la respuesta puede reintentar con seguridad; usarla con una solicitud distinta devuelve 409 (etapa 17, H4). Los clientes con Apache HttpClient 5 reintentan solos los 503 con `Retry-After`, también los POST: es seguro gracias a esta reproducción. Usuario o aeropuerto desconocido: 400; reserva, itinerario o pasajero inexistente: 404. Los errores de protocolo conservan sus estados (por ejemplo 405/415) con ProblemDetail. Los errores inesperados no revelan mensajes internos. No hay envío síncrono a notificaciones.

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

Verificación de la corrección de Swagger: 15 pruebas de seguridad y arquitectura aprobadas, sin fallos, errores ni omisiones (`.tools/swagger-local-verified.log`). Se comprobó documentación pública en local, restricción con prod activo y autenticación de reservas.

### Auditoría de la observabilidad (etapa 20)

16 hallazgos con evidencia, mapa de trazabilidad, orden de remediación y **su remediación** en [docs/20](20-auditoria-observabilidad.md). Las pruebas de detección son ahora permanentes (incluidas las de las alertas con `promtool`). Producción exige `ENVIRONMENT`, `SERVICE_VERSION`, `reservations.security.actor-ref-key` y `MANAGEMENT_ADDRESS`.

### Implementación de la observabilidad (etapa 21)

Qué se agregó sobre lo ya construido —consola legible en `local`, id de pedido del cliente, etiqueta de operación de negocio, escáner de secretos de la suite—, la tabla de trazabilidad de los 16 hallazgos, un registro real por tipo de evento, el mapa de trazabilidad y los comandos de verificación: [docs/21](21-implementacion-observabilidad.md).

## Imagen de contenedor — etapas 22 y 23

La aplicación se empaqueta con un [`Dockerfile`](../Dockerfile) multietapa (JDK 21 para compilar, JRE 21 sobre Alpine para ejecutar, jar por capas, usuario `10001`, bases fijadas por versión y digest) y un [`.dockerignore`](../.dockerignore). La imagen **no** ejecuta los tests: los de integración necesitan Docker y corren antes, en el pipeline.

```bash
docker compose --profile app  up -d --build   # la aplicación + PostgreSQL (puerto 8080, sólo en 127.0.0.1)
docker compose --profile full up -d --build   # además Redis, RabbitMQ y el catálogo de demostración
```

Sin esos perfiles nada cambia para quien corre la aplicación desde el IDE. Las sondas `/actuator/health/readiness` y `/liveness` están habilitadas en el puerto de gestión (9090), que **no se publica**. Decisiones, tabla de variables de entorno y mediciones (281 MiB, SIGTERM en 1,4 s): [docs/22](22-dockerfile.md). Auditoría con 9 hallazgos medidos —entre ellos 22 vulnerabilidades HIGH/CRITICAL en dependencias y un `.dockerignore` cuyos patrones de secretos sólo valen en la raíz—: [docs/23](23-auditoria-imagen.md). Todos se remediaron (§9 del mismo documento): quedan **2** críticas de `spring-webmvc` sin versión corregida en su rama (`.trivyignore`, caducan el 2026-12-31). Cambios que conviene conocer: la imagen **nace como `prod`** (compose la sobrescribe con `compose`), el build exige `--build-arg VERSION=… --build-arg REVISION=<sha>`, y `.mvn/maven.config` lleva todo repositorio a Maven Central.

## Pipeline de CI — etapa 24

Dos workflows en `.github/workflows/`: [`ci.yml`](../.github/workflows/ci.yml) (probar, medir, revisar dependencias y **publicar la imagen en GHCR**; no despliega) y [`scheduled-scans.yml`](../.github/workflows/scheduled-scans.yml) (escaneo diario de dependencias y semanal de la imagen, con aviso por issue). Los gates tienen su umbral en archivos del repositorio y un comando local idéntico al del CI:

```bash
./mvnw -Pintegration verify                          # tests + cobertura (≥ 92 % líneas, ≥ 78 % ramas; unitarios + integración)
./mvnw -Djacoco.skip=true compile spotbugs:check     # análisis estático (config/spotbugs-exclude.xml)
scripts/ci/dependency-scan.sh                        # vulnerabilidades en dependencias (CVSS ≥ 7,0; osv-scanner.toml)
```

La imagen se publica sólo desde `main` o un tag `vX.Y.Z`, y sólo si los tres gates pasaron para ese mismo commit; se etiqueta con `sha-<commit>` (nunca sólo `latest`) y se comprueba que lleva el commit correcto. Detalle, tablas de etapas, secretos, registro, escáner elegido y qué **no** se pudo verificar sin GitHub: [docs/24](24-pipeline-ci.md).

### Auditoría del pipeline — etapa 25

13 hallazgos del pipeline (ninguno de severidad máxima: no hay secretos expuestos ni forma de publicar sin tests): [docs/25](25-auditoria-pipeline.md). Los más relevantes, medidos aquí: un tag `vX.Y.Z` en cualquier commit publica una versión, los tests de integración **omitidos** cuentan como ejecutados, un SBOM truncado a 1 componente pasa en verde, la caché de Trivy nunca acierta y la etiqueta OCI `version` de `main` no coincide con `SERVICE_VERSION`. Los workflows **no se ejecutaron en GitHub**; las pruebas que sólo allí pueden hacerse están listadas con su resultado esperado.

Los 13 hallazgos de la etapa 25 se remediaron ([docs/25](25-auditoria-pipeline.md) §10): un tag sólo publica commits de `main`, cada commit de `main` tiene su propia corrida, los tests **omitidos** ya no cuentan como ejecutados (pisos en `config/test-floors.properties`), el SBOM debe coincidir exactamente con `dependency:list`, y la etiqueta de versión de la imagen coincide con `SERVICE_VERSION`. Los efectos que sólo ocurren en GitHub (concurrencia, cachés, etiqueta `main`, Sonar) están listados como pendientes de comprobar allí.

## Registros de decisiones de arquitectura — etapa 26

Las decisiones arquitectónicas del proyecto están en [docs/adr/](adr/README.md): **24 ADR** (los 3 que ya existían —0010, 0012 y 0015— y 21 nuevos, 0001–0008, 0013 y 0016–0027), un índice con el inventario de decisiones y las relaciones entre ellas, y las [79 alternativas descartadas](adr/alternativas-descartadas.md) reunidas. Cada ADR nuevo dice qué se decidió, qué se descartó y qué lo volvería a discutir, y qué mejoró y qué empeoró con prueba o archivo que lo respalde. `AdrFilesTest` custodia el formato. Los ADR 0010, 0012 y 0015 solo cambiaron su línea de *Estado*, con el enlace a lo que los reemplaza en parte.

### Auditoría de los ADR — etapa 27

[docs/27](27-auditoria-adr.md) contrasta los 22 ADR de entonces con el código: **16 hallazgos**, dos de severidad máxima. El ADR 0015 afirma que el `correlationId` del evento no es el id de la petición HTTP y hoy lo es (`ReservationPersistenceAdapter`), y el ADR 0012 describe la referencia de actor como SHA-256 cuando es un HMAC con clave. Seis errores estaban en los ADR escritos en la etapa 26 (por ejemplo, `Retry-After` sí figura ya en el contrato, y solo 9 de las 23 alertas usan la expresión que 0021 atribuye a todas). La remediación está aplicada (§8 de ese documento): estados y enlaces corregidos, los errores de los ADR de la etapa 26 corregidos en el lugar con una nota fechada, y dos ADR nuevos (0026, referencia de actor con HMAC; 0027, JSON estricto). `AdrFilesTest` (8 pruebas) custodia además la coherencia entre el *Estado*, el índice y los reemplazos. Suite unitaria: 386 pruebas sin fallos; las de integración no se repitieron en esta etapa.

## Diagramas de arquitectura — etapa 28

[docs/28-diagramas-c4.md](28-diagramas-c4.md) trae los diagramas C4 de **Contexto** y de **Contenedores** en Mermaid, con la tabla de elementos y de relaciones de la que salen, las diferencias entre el requerimiento de la etapa y el repositorio, y qué es opcional o degrada (Redis, RabbitMQ, el catálogo). Se validaron con Mermaid 11.4.1 en un navegador; no se probaron en GitHub. `C4DiagramsTest` custodia que los dos diagramas no se desalineen entre sí.

### Auditoría de los diagramas C4 — etapa 29

[docs/29](29-auditoria-c4.md) contrasta los diagramas con el código: **11 hallazgos**, uno de severidad máxima. Los dos bloques renderizan en tres versiones de Mermaid, pero **una flecha no se dibuja**: dos `Rel` con el mismo origen y destino (aplicación → RabbitMQ) y el visor conserva sólo la última, así que falta la publicación de hechos desde la outbox. Además el catálogo se marca como opcional igual que Redis y RabbitMQ aunque encendido puede rechazar una escritura, y el Sistema de notificaciones no existe en el repositorio. La remediación está aplicada (§9 de ese documento): una sola `Rel` por par, el catálogo distinguido de Redis y RabbitMQ, la convención de dirección escrita, `C4DiagramsTest` con 9 pruebas y un [comprobador de render](../scripts/docs/c4-render-check.html) manual que verifica que cada etiqueta se dibuja. Se decidió mantener el Sistema de notificaciones en los diagramas como contrato (H3). Queda sin resolver que dos etiquetas toquen una caja (H10).

