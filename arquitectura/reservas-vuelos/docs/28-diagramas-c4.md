# 28 — Diagramas C4 de Contexto y Contenedores

Etapa: documentación. Fecha: 2026-11-09. Los dos diagramas están escritos en Mermaid (`C4Context` y `C4Container`) para que vivan versionados junto al código. Todo lo que dicen se contrastó con `compose.yaml`, `application.properties`, `application-prod.properties`, `ManagementSecurityConfiguration`, `RabbitEventPublisher` y los ADR de [`docs/adr/`](adr/README.md); la sección 6 dice qué se comprobó y cómo.

## 0. Diferencias entre el requerimiento y el repositorio real

El requerimiento describe una variante algo distinta del proyecto. Los diagramas muestran **lo que el repositorio tiene**, no lo que el requerimiento supone:

| El requerimiento dice | El repositorio contiene | En los diagramas |
| --- | --- | --- |
| `com.ejemplo.reservations`, API `/v1/reservations` | `com.example.reservations`, API `/api/v1/reservas` | Se usa la ruta real |
| La API incluye «confirmación» | `Reserva` sólo tiene `ACTIVA` y `CANCELADA`; el controlador expone `POST`, `GET`, `GET` (lista), `PUT` y `DELETE`. No existe el caso de uso de confirmar | No se menciona la confirmación |
| `reservation.created`, `confirmed`, `modified`, `cancelled` publicados | Se publican **tres** (`created`, `modified`, `cancelled`). `confirmed` está reservado: su *binding* existe, pero no hay transición de dominio que lo emita (`ReservationEvent.Type`) | Se dicen tres hechos |
| Variables `JWT_JWK_SET_URI`, `JWT_ISSUER`, `JWT_AUDIENCE`; «en local se reemplaza por tokens HMAC de desarrollo» | `OIDC_JWK_SET_URI`, `OIDC_ISSUER`, `OIDC_AUDIENCE`. No hay tokens de desarrollo: sin emisor configurado la API rechaza todos los tokens, y las pruebas firman con claves efímeras ([ADR 0012](adr/0012-jwt-ownership-and-security-boundaries.md)) | Un solo IdP, sin sustituto local |
| PostgreSQL 17, RabbitMQ «4» | `postgres:18-alpine`, `rabbitmq:4.2-management`, `redis:7.4-alpine` en `compose.yaml` | Versiones de `compose.yaml` |
| `api-catalog` «con su propio MySQL» en `compose.yaml` | `api-catalog` es un **stub de demostración** (`python:3.12-alpine`, `scripts/api-catalog-stub/server.py`), sin MySQL, perfil `catalog` | El catálogo es un sistema externo; el stub no es un contenedor del sistema |
| Actuator expone los endpoints `outbox` y `messaging-dlq` | No existen. `management.endpoints.web.exposure.include` sólo lista `health,info,metrics,prometheus`, y la cadena del puerto 9090 deja pasar sin token únicamente `GET /actuator/health`, `/actuator/health/**` y `/actuator/prometheus` ([ADR 0020](adr/0020-separate-management-port.md)) | Operaciones consume sondas y métricas |
| «Cola de espera y dos dead letters» | Una cola principal (`notifications.reservations.v1`) y **una** DLQ (`notifications.reservations.v1.dlq`), ambas *quorum* | Una cola y una DLQ |
| Existe un «sistema de notificaciones» que consume | **No existe en este repositorio** ([ADR 0013](adr/0013-rabbitmq-events-with-transactional-outbox.md): «no hay un servicio de notificaciones»). Dentro de la aplicación hay un consumidor de referencia, opcional, que sólo registra la aceptación (`LocalNotificationEffect`) | Se dibuja como sistema externo porque la cola y el contrato son suyos, y se dice que su implementación no está aquí |
| ADR 0003, 0004 y 0005 | Esos números pertenecen a otra variante del repositorio. Aquí: 0012 (seguridad), 0013 (RabbitMQ y outbox), 0015 (garantías de entrega), 0010 (caché), 0008 (catálogo), 0016 (resiliencia), 0020 (puerto de gestión) | Se enlazan los ADR reales |
| `docs/messaging/topology.md` | `docs/13-topologia-mensajeria.md` | Se enlaza ése |

## 1. Elementos

Esta tabla es la fuente de los diagramas: cada nombre se escribe igual aquí, en el C1, en el C2 y en los ADR.

| Nombre | Tipo | Tecnología | Responsabilidad | Nivel |
| --- | --- | --- | --- | --- |
| Pasajero | Persona | Frontend web, móvil o de un socio (cliente de la API) | Reserva vuelos y gestiona sus reservas con su propio token | C1, C2 |
| Operaciones | Persona | Prometheus, Grafana o una consola con acceso a la red interna | Vigila la salud y las métricas del sistema | C1, C2 |
| Sistema de reservas de vuelos | Sistema (el propio) | Java 21, Spring Boot 3.5 | Registra, consulta, lista, modifica y cancela reservas; publica hechos de negocio | C1 |
| Proveedor de identidad (IdP) | Sistema externo | OIDC / JWT, JWKS | Emite los tokens y publica las claves con que se validan | C1, C2 |
| Catálogo de ciudades (api-catalog) | Sistema externo | API REST | Dice si un código de aeropuerto existe (`GET /cities?airportCode=XXX`) | C1, C2 |
| Sistema de notificaciones | Sistema externo | Consumidor AMQP (no implementado aquí) | Dueño de la cola `notifications.reservations.v1`; consume los hechos para avisar al pasajero | C1, C2 |
| Aplicación de reservas | Contenedor | Java 21, Spring Boot 3.5, puerto 8080 (API) y 9090 (gestión) | Un solo proceso: API REST, casos de uso, relay de la outbox (`@Scheduled`) y consumidor de referencia. **En el repositorio se llama `reservations` (servicio de `compose.yaml`) y `flight-reservations` (artefacto del pom y de la imagen)** | C2 |
| PostgreSQL | Contenedor | PostgreSQL 18, Flyway | Sistema de registro: reservas, usuarios, auditoría, outbox e inbox de deduplicación | C2 |
| Redis | Contenedor (opcional) | Redis 7.4 | Caché distribuida de existencia de códigos de aeropuerto; desactivada por omisión | C2 |
| RabbitMQ | Contenedor (opcional) | RabbitMQ 4.2 | Exchange `reservations.events.v1`, cola `notifications.reservations.v1` y su DLQ | C2 |

## 2. Relaciones

La flecha va del que inicia la llamada al que la atiende; en la mensajería, hacia donde viaja el mensaje. «Degrada» significa que el sistema sigue respondiendo con menos de lo habitual; «opcional» que puede estar apagado por configuración.

| # | Origen | Destino | Qué viaja | Protocolo | ¿Opcional o degrada? | Nivel |
| --- | --- | --- | --- | --- | --- | --- |
| R1 | Pasajero | Sistema de reservas de vuelos / Aplicación de reservas | Consulta y gestiona reservas: alta, lectura, listado, modificación y cancelación; `ETag` / `If-Match` | HTTPS/JSON con token JWT; **TLS sólo en el perfil `prod`** (en `compose` y en local, HTTP) | No: es la función del sistema | C1, C2 |
| R2 | Sistema de reservas de vuelos / Aplicación de reservas | Proveedor de identidad (IdP) | Petición de las claves públicas (JWKS) para validar firmas; el IdP no llama a nadie | HTTPS/JSON | **Imprescindible, con tolerancia**: las claves se guardan 5 min y, si el IdP no responde, se siguen sirviendo vencidas hasta 1 h; con el emisor sin configurar, o con la caché vacía y el IdP caído, no entra ningún token | C1, C2 |
| R3 | Sistema de reservas de vuelos / Aplicación de reservas | Catálogo de ciudades (api-catalog) | Consulta de cada código de aeropuerto del itinerario en `POST` y `PUT` | HTTPS/JSON | **Opcional** (apagado por omisión: se valida contra `AIRPORT_CODES`). Encendido, **puede rechazar una escritura**: con el catálogo caído se sirve dato positivo viejo hasta 2 h con la cabecera `X-Degraded`; **sin dato viejo, 503** `CATALOGO_NO_DISPONIBLE` | C1, C2 |
| R4 | Sistema de reservas de vuelos | Sistema de notificaciones | Hechos de reserva: creada, modificada, cancelada | Mensajería asíncrona | **Opcional y diferida**: nada de lo que el usuario espera depende de ella | C1 |
| R5 | Operaciones | Sistema de reservas de vuelos / Aplicación de reservas | Sondas de salud y métricas Prometheus por el puerto 9090, **no publicado hacia afuera** (la etiqueta del diagrama lo abrevia a «9090 interno» o «9090, no publicado») | HTTP (red interna) | No | C1, C2 |
| R6 | Aplicación de reservas | PostgreSQL | Reservas, usuarios, auditoría, `outbox_message` e inbox, en una transacción local | JDBC | No: sin PostgreSQL no hay servicio | C2 |
| R7 | Aplicación de reservas | Redis | Lectura y escritura de la caché de existencia de aeropuertos | RESP | **Opcional**, y **dentro de la ruta de `POST`/`PUT` cuando se enciende**; un fallo suelto es un *miss* (se consulta al origen); con el circuito abierto, o al agotar el tope de espera por petición, se usa una **copia local por instancia** de ≤ 1 min | C2 |
| R8 | Aplicación de reservas | RabbitMQ | El relay de la outbox publica los hechos ya confirmados en PostgreSQL | AMQP | **Opcional**; si cae, las filas quedan `PENDING` en la outbox y las respuestas HTTP no cambian | C2 |
| R9 | RabbitMQ | Aplicación de reservas | El broker entrega al consumidor de referencia los hechos de su cola; éste confirma y guarda el inbox en PostgreSQL | AMQP | **Opcional** (`MESSAGING_CONSUMER_ENABLED`, apagado por omisión) y **alternativo** al Sistema de notificaciones sobre la misma cola | C2 |
| R10 | RabbitMQ | Sistema de notificaciones | El broker entrega los hechos de `notifications.reservations.v1` al consumidor, que confirma. **El consumidor no existe en este repositorio**: es el contrato | AMQP | Opcional y **alternativo** a R9 | C2 |

R4 es la forma que el C1 da a R8 + R10: el C1 no muestra brokers. El sentido de R9 y R10 es el del mensaje (del broker al consumidor), por la convención del encabezado.

## 3. Diagrama de Contexto (C1)

```mermaid
C4Context
    title Contexto del sistema de reservas de vuelos

    Person(pasajero, "Pasajero", "Reserva vuelos y gestiona sus reservas desde un frontend web, móvil o de un socio")
    Person(operaciones, "Operaciones", "Vigila la salud y las métricas del sistema")

    System_Ext(idp, "Proveedor de identidad (IdP)", "Emite los tokens JWT y publica las claves con que se validan")

    System(reservas, "Sistema de reservas de vuelos", "Registra, consulta, lista, modifica y cancela reservas. Publica los hechos de negocio")

    System_Ext(catalogo, "Catálogo de ciudades (api-catalog)", "Dice si un código de aeropuerto existe")
    System_Ext(notificaciones, "Sistema de notificaciones", "Consume los hechos de reserva para avisar al pasajero. Su implementación no está en este repositorio")

    Rel(pasajero, reservas, "Consulta y gestiona sus reservas", "HTTPS/JSON (TLS en prod), JWT")
    Rel(reservas, idp, "Claves (JWKS)", "HTTPS/JSON")
    Rel(reservas, catalogo, "Valida aeropuertos (opcional, puede rechazar)", "HTTPS/JSON")
    Rel(reservas, notificaciones, "Publica hechos de reserva (opcional)", "Mensajería asíncrona")
    Rel(operaciones, reservas, "Salud y métricas (9090 interno)", "HTTP, red interna")

    UpdateRelStyle(reservas, catalogo, $textColor="#b91c1c", $lineColor="#b91c1c")
    UpdateRelStyle(reservas, notificaciones, $textColor="#b45309", $lineColor="#b45309")
    UpdateLayoutConfig($c4ShapeInRow="3", $c4BoundaryInRow="1")
```

**Leyenda.** La flecha va del que inicia la llamada al que la atiende; en la mensajería, hacia donde viaja el mensaje. Ocre: nunca hace fallar una petición. Rojo: opcional, pero **encendido puede rechazar una escritura**. Sin color especial: imprescindible. «TLS en prod»: en el perfil `prod` la API sirve HTTPS; en `compose` y en local, HTTP.


## 4. Diagrama de Contenedores (C2)

```mermaid
C4Container
    title Contenedores del sistema de reservas de vuelos

    Person(pasajero, "Pasajero", "Reserva vuelos y gestiona sus reservas desde un frontend web, móvil o de un socio")
    Person(operaciones, "Operaciones", "Vigila la salud y las métricas del sistema")

    System_Boundary(sistema, "Sistema de reservas de vuelos") {
        Container(app, "Aplicación de reservas", "Java 21, Spring Boot 3.5", "Un solo proceso: API REST /api/v1/reservas (puerto 8080), casos de uso, relay de la outbox y consumidor de referencia. Gestión en el puerto 9090")
        ContainerQueue(rabbitmq, "RabbitMQ", "RabbitMQ 4.2", "Opcional. Exchange reservations.events.v1, cola notifications.reservations.v1 y su DLQ")
        ContainerDb(postgres, "PostgreSQL", "PostgreSQL 18, Flyway", "Sistema de registro: reservas, usuarios, auditoría, outbox e inbox de deduplicación")
        ContainerDb(redis, "Redis", "Redis 7.4", "Opcional. Caché de existencia de códigos de aeropuerto; apagada por omisión")
    }

    System_Ext(idp, "Proveedor de identidad (IdP)", "Emite los tokens JWT y publica las claves con que se validan")
    System_Ext(catalogo, "Catálogo de ciudades (api-catalog)", "Dice si un código de aeropuerto existe")
    System_Ext(notificaciones, "Sistema de notificaciones", "Consume los hechos de reserva para avisar al pasajero. Su implementación no está en este repositorio")

    Rel(pasajero, app, "Consulta y gestiona sus reservas", "HTTPS/JSON (TLS en prod), JWT")
    Rel(operaciones, app, "Salud y métricas (9090, no publicado)", "HTTP, red interna")
    Rel(app, idp, "Claves (JWKS)", "HTTPS/JSON")
    Rel(app, catalogo, "Valida aeropuertos (opcional, puede rechazar)", "HTTPS/JSON")
    Rel(app, postgres, "Lee y escribe reservas, outbox e inbox", "JDBC")
    Rel(app, redis, "Caché de aeropuertos (opcional)", "RESP")
    Rel(app, rabbitmq, "Publica hechos desde la outbox (opcional)", "AMQP")
    Rel(rabbitmq, app, "Consumidor de referencia (opcional, alternativo)", "AMQP")
    Rel(rabbitmq, notificaciones, "Su cola (opcional, alternativo)", "AMQP")

    UpdateElementStyle(redis, $bgColor="#92400e", $borderColor="#78350f")
    UpdateElementStyle(rabbitmq, $bgColor="#92400e", $borderColor="#78350f")
    UpdateRelStyle(app, catalogo, $textColor="#b91c1c", $lineColor="#b91c1c")
    UpdateRelStyle(app, redis, $textColor="#b45309", $lineColor="#b45309")
    UpdateRelStyle(app, rabbitmq, $textColor="#b45309", $lineColor="#b45309")
    UpdateRelStyle(rabbitmq, app, $textColor="#b45309", $lineColor="#b45309")
    UpdateRelStyle(rabbitmq, notificaciones, $textColor="#b45309", $lineColor="#b45309")
    UpdateLayoutConfig($c4ShapeInRow="3", $c4BoundaryInRow="1")
```

**Leyenda.** La misma del C1. «Alternativo»: el consumidor de referencia y el Sistema de notificaciones **no deben estar activos a la vez** sobre la cola `notifications.reservations.v1` (se repartirían los mensajes); es una regla de despliegue, el código no la impone. PostgreSQL y el IdP son imprescindibles: sin PostgreSQL no hay servicio, y sin las claves del IdP, pasada la tolerancia de la sección 5, no entra ningún token.


## 5. Notas: lo que el dibujo no alcanza a decir

**Qué depende de qué para responder.**
- **Imprescindibles:** PostgreSQL y las claves del IdP. Sin PostgreSQL no hay servicio. Las claves del IdP se guardan 5 min y, si el IdP no responde, se siguen usando vencidas hasta 1 h (`JwksDecoders`); después, o con la caché vacía, no entra ningún token.
- **Opcional, pero puede rechazar una escritura:** el catálogo de ciudades. Es la única llamada síncrona externa en la ruta del usuario; por eso tiene circuito, reintento sólo sobre el `GET`, dato viejo positivo hasta 2 h y plazo por petición. Sin dato viejo, el `POST`/`PUT` recibe 503 ([ADR 0008](adr/0008-external-airport-catalog-adapter.md), [ADR 0016](adr/0016-resilience-per-dependency-circuit-breaker-retry-fallback.md), [ADR 0017](adr/0017-request-deadline-budget.md)).
- **Opcionales que nunca rechazan una petición:** Redis y RabbitMQ. Redis, cuando se enciende, **sí está en la ruta** de `POST`/`PUT` (se consulta en cada validación), pero falla abierto: un fallo suelto es un *miss* y se consulta al origen; con el circuito abierto, o agotado el tope de espera por petición, se usa una copia local por instancia de ≤ 1 min ([ADR 0010](adr/0010-cache-public-data-only.md), `CircuitBreakingAirportExistenceCache`). RabbitMQ sólo recibe lo que la outbox ya guardó, fuera de la transacción de la petición ([ADR 0013](adr/0013-rabbitmq-events-with-transactional-outbox.md)).

**Qué garantiza la mensajería** ([docs/13](13-topologia-mensajeria.md), [ADR 0015](adr/0015-durable-messaging.md)):
- El hecho se guarda en PostgreSQL en la **misma transacción** que la reserva; si hay 2xx, el hecho existe. No hay transacción distribuida con el broker.
- Entrega **al menos una vez**: un mensaje puede llegar repetido (por eso el inbox deduplica por `messageId`) y **no hay orden de negocio** garantizado (se resuelve por `reservationVersion`).
- El relay publica con confirmaciones y `mandatory`: un hecho sin cola destino no se marca publicado.
- Con `MESSAGING_ENABLED=false` (valor por omisión) no hay relay: los hechos se acumulan en la outbox y no se pierden.
- La cola y su DLQ son *quorum*, sin TTL, con límite de 10 MiB y rechazo de publicaciones al llenarse. Hay una sola DLQ.
- Hechos publicados: creada, modificada y cancelada. `reservation.confirmed.v1` tiene *binding* pero no emisor.
- El consumidor de referencia de la aplicación y el Sistema de notificaciones son **alternativos**: leen la misma cola y, si estuvieran activos a la vez, se repartirían los mensajes. `docs/13` §1 prevé que otros consumidores tengan cola propia.

**Dos puertos.** La API escucha en el 8080 (TLS en el perfil `prod`, HTTP en `compose`); la gestión, en el 9090, por omisión sólo en `127.0.0.1` y sin publicar. Su protección es la red, no un token ([ADR 0020](adr/0020-separate-management-port.md)).

**Lo que no se dibuja, a propósito.**
- Cómo obtiene el Pasajero su token: es entre su frontend y el IdP y no pasa por este sistema.
- Prometheus, Grafana, Loki y Alloy: son herramientas de Operaciones, opcionales en `compose.yaml` con perfiles aparte.
- El stub `api-catalog` de `compose.yaml`: sólo existe para desarrollo.
- Una implementación del Sistema de notificaciones: no hay ninguna aquí; lo que se dibuja es su contrato (la cola es suya).
- Nada planeado: no hay réplica, ni segundo nodo del broker, ni servicio separado para el relay.

**Limitaciones del formato.** Mermaid C4 es experimental: no dibuja líneas punteadas ni deja marcar una relación como opcional, así que lo opcional se dice **en la etiqueta** y con color. El color no es la única señal: sin él, el texto sigue diciéndolo. **La disposición la decide el visor**, no el autor: con Mermaid 11.4.1 el renderizador puso dos elementos por fila sin respetar `$c4ShapeInRow`, y en el C2 las flechas de Pasajero y Operaciones pasan por detrás de la fila de sistemas externos para llegar a la aplicación; en el C1 la etiqueta de la relación con el IdP roza el borde de la caja del sistema. Se probaron otras disposiciones (otro orden de declaración, configuración por *frontmatter*, un límite aparte para los externos) y ninguna fue mejor, así que se dejó la más limpia. Lo exacto de cada flecha está en la tabla de la sección 2, no en el dibujo.

## 6. Verificación y ubicación

**Cómo se comprobó cada afirmación.** Por lectura del código y la configuración, no por ejecución del sistema: ninguna de las relaciones se observó en vivo en esta etapa.

| Afirmación | Dónde se comprobó |
| --- | --- |
| Rutas de la API | `ReservationController` (`@RequestMapping("/api/v1/reservas")`, cinco métodos) |
| Tres hechos publicados | `ReservationEvent.Type`; `RabbitEventPublisher.topology` enlaza cuatro claves |
| Una cola y una DLQ, *quorum* | `RabbitEventPublisher.topology` |
| Relay y consumidor opcionales | `MessagingConfiguration` y `MessagingScheduler` (`@ConditionalOnProperty`); `application.properties` (`reservations.messaging.*` en `false`) |
| Redis y catálogo apagados por omisión | `application.properties` (`reservations.airport-cache.redis-enabled`, `reservations.airport-provider.enabled`) |
| Gestión en 9090 y qué deja pasar | `application.properties`, `ManagementSecurityConfiguration` |
| TLS en `prod` | `application-prod.properties` (`server.ssl.enabled=true`) |
| Versiones | `compose.yaml` |
| Tablas | `src/main/resources/db/migration` |

**Verificación de sintaxis y de lo dibujado.** «Renderiza» no basta: la auditoría de [docs/29](29-auditoria-c4.md) encontró que Mermaid descartaba una flecha cuando dos `Rel` compartían origen y destino, y el bloque seguía renderizando «sin errores». Por eso hay dos comprobaciones:
- `C4DiagramsTest` (en cada `mvn test`): un bloque `C4Context` y uno `C4Container`; los sistemas externos y las personas iguales en C1 y C2; **ningún par origen–destino repetido** en un mismo bloque; toda relación con etiqueta y protocolo; el C1 sin piezas internas; lo opcional dicho en la etiqueta; sin URL ni IP; enlaces válidos. **No renderiza**: no puede ver una flecha que el visor descarte por otra causa.
- [`scripts/docs/c4-render-check.html`](../scripts/docs/c4-render-check.html) (manual, con un navegador y Mermaid desde un CDN público; ver su cabecera): renderiza los dos bloques y comprueba que **cada etiqueta de cada `Rel` aparece en el SVG**. No está en el CI.

Se probó con Mermaid 10.9.3, 11.4.1 y 11.12.0 en el navegador integrado; no en GitHub.

**Dónde están y desde dónde se enlazan.**
- Archivo: `docs/28-diagramas-c4.md`.
- Enlazado desde el [`README.md`](../README.md) del repositorio y desde los ADR [0002](adr/0002-normalized-relational-model-flyway.md), [0008](adr/0008-external-airport-catalog-adapter.md), [0010](adr/0010-cache-public-data-only.md), [0012](adr/0012-jwt-ownership-and-security-boundaries.md), [0013](adr/0013-rabbitmq-events-with-transactional-outbox.md), [0015](adr/0015-durable-messaging.md), [0016](adr/0016-resilience-per-dependency-circuit-breaker-retry-fallback.md) y [0020](adr/0020-separate-management-port.md), que documentan lo que muestra.
- Si cambia una decisión de esos ADR, hay que revisar este documento: no hay nada que lo obligue salvo `C4DiagramsTest` para los nombres.
