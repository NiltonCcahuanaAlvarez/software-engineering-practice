# 21 — Implementación de la observabilidad: logging estructurado, métricas y alertas

Estado: **implementado y verificado** (2026-11-07). Este documento responde al requerimiento de la etapa 21 contra el repositorio **real**. La mayor parte de lo que pide ya se construyó en las etapas 19 (diseño e implementación) y 20 (auditoría y remediación: `docs/19-observabilidad.md` §12, `docs/20-auditoria-observabilidad.md` §9); aquí está lo que esta etapa **agregó**, lo que el requerimiento supone y el repositorio no tiene, y la tabla pedida con los 16 hallazgos.

La suite completa (`scripts/docker-dev.ps1 Test`) terminó en **BUILD SUCCESS: 369 pruebas unitarias/de arquitectura y 67 de integración, sin fallos (0 omitidas)**.

## 0. Diferencias entre el requerimiento y el repositorio (decisiones, no omisiones)

| El requerimiento dice | El repositorio tiene | Qué se hizo |
| --- | --- | --- |
| `logback-spring.xml` y una dependencia con versión fija en el `pom.xml` | **Ninguno de los dos.** Spring Boot **3.5.16** trae el formateador ECS y lo activa por propiedades (`logging.structured.format.console=ecs`); verificado en el jar. Una dependencia (p. ej. un codificador de Logstash) sería código que mantener para algo que el framework ya hace (`docs/19` §1.1) | Se mantiene la decisión. El **perfil de desarrollo legible** que pedía el `logback-spring.xml` se hace con propiedades (`application-local.properties`, §3.2). La única dependencia nueva de esta etapa es `junit-platform-launcher` (alcance de prueba, versión fijada por el BOM de JUnit que importa Boot) |
| `CorrelationIdFilter` con `X-Correlation-Id`, MDC con `correlationId` y `clientIp` | `RequestSafetyFilter` y la cabecera `X-Request-ID`. El MDC lleva `correlationId` y `actorRef`; **`clientIp` no se escribe a propósito** (dato personal; `docs/19` §3.3) | **Nuevo en esta etapa:** el filtro acepta un id que traiga el cliente, **solo si es un UUID canónico**, en `X-Request-ID` o en `X-Correlation-Id` (alias). Antes lo ignoraba por completo. Ver el riesgo en §6 |
| `PiiMasker` y `LogSanitizer`; "todo dato externo pasa por `LogSanitizer` y los emails por `PiiMasker`" | **No existen.** Los datos de origen externo no se escriben (los registros llevan tipos, códigos y ids internos); un valor con salto de línea no puede fabricar un registro porque el JSON lo escapa; y `RedactingJsonCustomizer` (última red) redacta secretos, JWT, cabeceras de autenticación y emails | No se inventan clases con esos nombres. La equivalencia está en `docs/19` §3.3 y `docs/20` §9 |
| `application.yml`, `HexagonalArchitectureTest` | `application.properties`; `ArchitectureTest` (con reglas nuevas de logging) | — |
| `JdbcAuditTrailAdapter`, `OutboxEndpoint`, `DeadLetterEndpoint`, "se conservan tal como están" | **No existen.** La auditoría es la tabla `reservation_security_audit` (escrita en la misma transacción); no hay endpoints de Actuator propios | No hay nada que conservar ni que romper |
| "las tareas programadas: el relay del outbox y la purga" | El relay existe; **la purga no es código**, es `scripts/messaging-retention.sql` (rol de mantenimiento, sin tarea programada) | Cada ciclo de las tareas que sí existen abre su propio `correlationId`. La purga queda como limitación (§6) |
| `ReservationEventListener`, `OutboxDispatcherService` en `application/service` | `OutboxDispatcherService`, `NotificationConsumerService` y `NotificationWorker` en `application/messaging`; reponen la correlación por el puerto `LogContext` (sin tocar el MDC) | — |
| PostgreSQL 17, Redis 7, RabbitMQ 4 | PostgreSQL **18**, Redis **7.4**, RabbitMQ **4.2** | — |
| `RestCityCatalogClient`, `RetryingCityCatalogClient`, `CachingAirportCatalog` | `RestCityLookupClient`, `RetryingCityLookupClient`, `BudgetedCityLookupClient`, `CircuitBreakingCityLookupClient`, `CachingAirportCatalog` | `RestCityLookupClient` no escribe logs: el fallo de cada llamada lo registra `BudgetedCityLookupClient` (campos `dependency`, `outcome`, `duration_ms`), sin el código de ciudad |

**Lo que ya estaba hecho antes de esta etapa** (no se rehace): JSON ECS por propiedades; ninguna llamada de log con el dato interpolado (`StructuredLogShapeTest`); MDC con `correlationId` y `actorRef` en peticiones, ciclos y mensajes; `X-Request-ID` hacia el catálogo; los eventos críticos (rechazo de autenticación y de límite, conflicto de versión por `error.code`, respuesta degradada, mensaje a dead letter); 48 métricas propias con cardinalidad cerrada; Prometheus + Grafana + Loki + Alloy como perfiles opcionales de `compose.yaml`; 23 alertas con acción (11 de resiliencia y 12 de observabilidad); trazas **pospuestas** con punto de extensión escrito; y la remediación de los 16 hallazgos.

**Lo que esta etapa agregó:**

1. **Consola legible en desarrollo** (perfil `local`), con el JSON a archivo.
2. **El cliente puede traer su `X-Request-ID`** (UUID canónico) y seguir su pedido de punta a punta.
3. **Etiqueta `operation`** (`create`, `find`, `list`, `modify`, `cancel`, `other`) en `http.server.requests` y campo `operation` en la línea de acceso: latencia y tasa de error **por operación de negocio**, que el requerimiento pide y que antes se obtenía solo deduciéndola de `method` + `uri`. Dos paneles nuevos.
4. **Verificación automática de que la salida de la suite no contiene secretos ni datos personales** (`NoSecretsInTestOutputListener`), que antes era una inspección manual con `grep`: ahora hace fallar el build.
5. **Correlación en las transiciones automáticas de circuito** (`OPEN → HALF_OPEN` ocurre en el hilo del circuito, sin petición): salían sin `correlationId`; ahora llevan el de la petición que las provocó o el literal `none`.

## 1. Tabla de trazabilidad: hallazgo de la auditoría → mitigación → archivos → prueba

Rutas relativas a `src/main/java/com/example/reservations/infrastructure/` (código) y `src/test/java/com/example/reservations/` (pruebas). El detalle de cada fila, con lo que queda, está en `docs/20-auditoria-observabilidad.md` §9.

| Hallazgo | Mitigación implementada | Archivos | Prueba que lo verifica |
| --- | --- | --- | --- |
| **O-01** API key del catálogo en claro con DEBUG del cliente HTTP | La última red redacta por **valor** (secretos del entorno) y por **forma** (cabeceras, `nombre=valor`); ningún logger de librerías puede configurarse bajo INFO | `logging/RedactingJsonCustomizer`, `application.properties` | `RedactingJsonCustomizerTest`; `ObservabilityIT.theCatalogReceivesTheRequestIdAndTheApiKeyNeverReachesTheOutputEvenAtDebug`; `ApplicationPropertiesTest.loggersThatDump…` |
| **O-02** Flyway escribe `sslpassword` de la URL JDBC | Producción rechaza una URL con credenciales; la red las redacta | `security/ProductionSecurityGuard` | `SecurityPolicyTest.productionRefusesCredentialsCarriedByTheJdbcUrl`; `ObservabilityIT.flywayNeverWritesSecrets…` |
| **O-03** escritura fallida invisible; defecto de serialización como 503 | Registro + métrica de la escritura fallida; la serialización es un 500 | `adapter/in/rest/ReservationExceptionHandler`, `adapter/out/persistence/ReservationPersistenceAdapter`, `resilience/ErrorCategory` | `ReservationExceptionHandlerObservabilityTest`; `ReservationPersistenceAdapterTest.serializationFailureRollsBackReservation` |
| **O-04** la causa del error no está en el log ni en la métrica | `error.code` y `outcome` en la línea de acceso; contador `reservations.errors{codigo}`; etiqueta `error_code` | `observability/ErrorCodes`, `observability/ErrorCodeObservationConvention`, `security/RequestSafetyFilter`, `security/SecurityProblems` | `ObservabilityIT.aVersionConflictIsIdentifiable…` |
| **O-05** alertas ciegas a la primera aparición | 9 reglas con `(increase(x[w]) > 0) or (x > 0 unless x offset w)`; pruebas con `promtool` | `docs/ops/*.yml`, `ops/prometheus/tests/alerts.test.yml` | `AlertRulesPromtoolIT` |
| **O-06** cuarentena silenciosa del inbox | El almacén registra y cuenta cada resultado | `adapter/out/persistence/JdbcNotificationInbox`, `application/messaging/NotificationConsumerService`, `observability/ObservedNotificationInbox` | `PostgresPersistenceIT.everyOutcomeOfReceivingAMessage…` |
| **O-07** puntos ciegos sin alerta | Señal de salud de las claves del emisor, muestreo del outbox que no se traga el fallo, sonda de la base, 6 alertas | `security/JwksDecoders`, `security/SecurityConfiguration`, `adapter/out/persistence/MessagingMetrics`, `observability/HealthGauges` | `JwksSignalsTest`, `MessagingMetricsTest`, `HealthGaugesTest` |
| **O-08** la llamada al catálogo no lleva la correlación | `X-Request-ID` saliente (solo un UUID de petición) | `config/AirportProviderConfiguration`, `logging/Correlation` | `ObservabilityIT.theCatalogReceivesTheRequestId…` |
| **O-09** `poisoned` y `unroutable` sin `messageId` | Los ganchos reciben el mensaje identificado | `adapter/out/messaging/RabbitEventPublisher`, `adapter/in/messaging/RabbitNotificationConsumer`, `config/MessagingConfiguration` | `RabbitMessagingIT` (broker real) |
| **O-10** una línea por petición ante un fallo de dependencia | Una por minuto y causa, con `suppressed` | `resilience/ThrottledLog`, `adapter/in/rest/ReservationExceptionHandler` | `ReservationExceptionHandlerObservabilityTest`, `ThrottledLogTest` |
| **O-11** redacción de costo cuadrático | Lineal y con cota de 8 192 caracteres | `logging/RedactingJsonCustomizer` | `RedactingJsonCustomizerTest.redactionCostStaysLinear…` |
| **O-12** valores por omisión de desarrollo en producción | El arranque falla sin `ENVIRONMENT`, `SERVICE_VERSION`, `actor-ref-key` y `MANAGEMENT_ADDRESS` | `security/ProductionSecurityGuard` | `SecurityPolicyTest.productionRequiresTheObservabilityIdentityOfTheDeployment` |
| **O-13** severidad inconsistente con la alerta | Una alerta `page` se registra `ERROR` | `adapter/in/rest/ReservationExceptionHandler` | `ReservationExceptionHandlerObservabilityTest.anExpiredCatalogCredential…` |
| **O-14** la carga compartida rompe la correlación | Cada petición que esperaba deja su registro con `loadedBy` | `adapter/out/airport/CachingAirportCatalog` | `CachingAirportCatalogSharedFailureLogTest` |
| **O-15** higiene de métricas | Categorías cerradas, respuestas degradadas por respuesta, lecturas de identidad en el tramo, consumidor para cada métrica | `resilience/ErrorCategory`, `security/RequestSafetyFilter`, `adapter/out/persistence/IdentityAccessPersistenceAdapter`, `ops/grafana/dashboards/reservations.json` | `EveryCustomMetricHasAConsumerTest`, `ErrorCategoryTest` |
| **O-16** acceso 4xx sin límite | Una línea por actor, ruta y estado cada 10 s | `security/RequestSafetyFilter` | `ObservabilityIT.repeatedRejectedReadsFromOneActor…` |
| *Etapa 21* consola legible en desarrollo | Patrón con correlación y campos en el perfil `local`; JSON a archivo | `src/main/resources/application-local.properties` | `LocalConsoleFormatTest` |
| *Etapa 21* seguir un pedido con un id conocido | El filtro acepta `X-Request-ID` / `X-Correlation-Id` solo si es un UUID canónico | `security/RequestSafetyFilter` | `RequestSafetyFilterAccessLogTest.aClientCanBringItsOwnRequestId…`; `ObservabilityIT.aRequestWithAKnownIdLeavesThatSameValue…`; `RabbitMessagingIT.theCorrelationOfTheOriginatingRequestCrosses…` |
| *Etapa 21* latencia y error por operación de negocio | Etiqueta `operation` (6 valores) y campo `operation`; dos paneles | `observability/Operations`, `observability/ErrorCodeObservationConvention`, `security/RequestSafetyFilter`, `ops/grafana/dashboards/reservations.json` | `OperationsTest`; `ObservabilityIT.theApiMetricIsLabelledByBusinessOperation…` |
| *Etapa 21* ningún secreto ni PII en la salida de la suite, de forma automática | Un `LauncherSessionListener` copia la salida de toda la suite y hace **fallar el build** si encuentra una forma (JWT, `Bearer`, email) o un valor conocido | `src/test/java/…/NoSecretsInTestOutputListener`, `src/test/resources/META-INF/services/…LauncherSessionListener`, `pom.xml` (`junit-platform-launcher`, alcance de prueba) | `NoSecretsInTestOutputListenerTest`; comprobado además plantando un canario en una prueba temporal: el build **falló** |
| *Etapa 21* correlación en las transiciones automáticas de circuito | Alcance con la correlación vigente o `none` | `resilience/ResilienceConfiguration` | `ResilienceConfigurationTest.aTransitionOutsideAnyRequest…` |

## 2. Archivos creados o modificados

El requerimiento pide el contenido completo de cada archivo. No se pega aquí: son más de cien archivos entre código, pruebas, propiedades, compose y reglas, y el contenido vigente de cada uno **es el repositorio** (pegarlo duplicaría una fuente de verdad). Estos son, por paquete, los de esta línea de trabajo (etapas 19–21):

| Paquete / carpeta | Archivos |
| --- | --- |
| `application/port/out` | `LogContext` (nuevo) |
| `application/messaging`, `application/service` | `OutboxDispatcherService`, `NotificationConsumerService`, `NotificationWorker`, `ReservationService` (logs por SLF4J y correlación por `LogContext`) |
| `infrastructure/logging` | `Correlation`, `MdcLogContext`, `RedactingJsonCustomizer`, `StackFrames`, `LifecycleLogger` (nuevos) |
| `infrastructure/observability` | `ErrorCodes`, `ErrorCodeObservationConvention`, `Operations`, `HealthGauges`, `ObservedDispatchStore`, `ObservedNotificationInbox`, `ObservedReservationStore`, `ObservedBookingCatalog` (nuevos) |
| `infrastructure/security` | `RequestSafetyFilter`, `SecurityProblems`, `SecurityConfiguration`, `ProductionSecurityGuard`, `JwksDecoders`, `ActorRefs` (nuevo), `ManagementSecurityConfiguration` (nuevo) |
| `infrastructure/resilience` | `ThrottledLog`, `ErrorCategory` (nuevo), `RequestBudget`, `ResilienceConfiguration`, `DegradedResponses` |
| `infrastructure/adapter/in/rest` | `ReservationExceptionHandler` |
| `infrastructure/adapter/in/scheduling`, `in/messaging` | `MessagingScheduler`, `RabbitNotificationConsumer` |
| `infrastructure/adapter/out/*` | `persistence/{JdbcNotificationInbox, JdbcDispatchStore, MessagingMetrics, MessageFields, IdentityAccessPersistenceAdapter, ReservationPersistenceAdapter}`, `airport/{BudgetedCityLookupClient, CachingAirportCatalog}`, `messaging/RabbitEventPublisher` |
| `infrastructure/config` | `AirportProviderConfiguration`, `MessagingConfiguration`, `ReservationConfiguration` |
| `src/main/resources` | `application.properties`, `application-local.properties` |
| Raíz | `pom.xml`, `compose.yaml`, `docs/ops/{resilience-alerts,observability-alerts}.yml`, `ops/prometheus/{prometheus.yml, tests/alerts.test.yml}`, `ops/grafana/**`, `ops/alloy/config.alloy`, `.gitignore` |
| Pruebas | `NoSecretsInTestOutputListener(+Test)`, `StructuredLogShapeTest`, `EveryCustomMetricHasAConsumerTest`, `AlertRulesPromtoolIT`, `ObservabilityFilesTest`, `ArchitectureTest`, `logging/{ObservabilityIT, CorrelationTest, RedactingJsonCustomizerTest, LocalConsoleFormatTest}`, `observability/{ObservedDecoratorsTest, HealthGaugesTest, OperationsTest}`, `security/{RequestSafetyFilterAccessLogTest, RequestSafetyFilterSlowBodyTest, JwksSignalsTest, SecurityPolicyTest}`, `adapter/in/rest/ReservationExceptionHandlerObservabilityTest`, `adapter/out/airport/{CatalogCallsMetricTest, CachingAirportCatalogSharedFailureLogTest}`, `adapter/out/persistence/MessagingMetricsTest`, `application/messaging/MessagingLogContextTest`, `resilience/{ThrottledLogTest, ErrorCategoryTest}` |

## 3. Esquema de log final, con un registro real por tipo de evento

### 3.1 Campos

| Campo | Tipo | Origen | Obligatorio |
| --- | --- | --- | --- |
| `@timestamp`, `log.level`, `log.logger`, `message`, `process.thread.name` | string | el registro (el `message` es una frase constante) | sí |
| `service.name`, `service.version`, `service.environment`, `service.node.name` | string | `spring.application.name`, `SERVICE_VERSION`, `ENVIRONMENT`, host | sí |
| `correlationId` | UUID, o `none` / `startup` / `shutdown` | **MDC**: la petición, el ciclo de la tarea, o el mensaje | sí en todo registro propio |
| `actorRef` | 12 hex (HMAC) | **MDC**: la identidad de la petición | si hay petición |
| `event` | string de un catálogo cerrado de 21 | par clave-valor | sí |
| `reservationId`, `messageId`, `messageType`, `version`, `operation`, `route`, `http.request.method`, `http.response.status_code`, `outcome`, `error.code`, `duration_ms`, `catalog_calls`, `catalog_ms`, `degraded`, `dependency`, `category`, `errorClass`, `reason`, `attempt`, `task`, `suppressed`, `loadedBy`… | varios | pares clave-valor del evento | contextuales |

Los nombres con punto (`http.request.method`, `error.code`) salen **anidados** (`"http":{"request":{"method":…}}`), como en ECS. `actorRef` y `correlationId` viajan **solo por el MDC**, nunca como par clave-valor (un nombre repetido pierde el registro entero; `StructuredLogShapeTest` lo impide).

### 3.2 Formatos por perfil

- **Cualquier perfil salvo `local`** (pruebas, staging, producción): una línea JSON ECS por registro, a consola.
- **Perfil `local`**: consola legible y el JSON a `logs/reservations.json`:

```
16:42:21.531  INFO [0b8e1c7a-5d3f-4a8e-9b21-7c6d5e4f3a21] http.access : Petición atendida event="http.request" http.request.method="GET" route="/api/v1/reservas/{id}" http.response.status_code="401" outcome="client_error" duration_ms="48" operation="find"
```

(salida real de la aplicación local con un `X-Request-ID` conocido; los registros de librería llevan `[none]`).

### 3.3 Registros reales

Cada línea es la que produjo el código en la suite completa (formato ECS de consola); solo se cambió el nombre del host y el pid. Los eventos marcados "sin registro JSON" no aparecieron en ningún registro JSON de la suite (la suite de mensajería usa Logback plano); sus campos están fijados por la prueba que se indica.

**`http.request`**

```json
{"@timestamp":"2026-11-07T21:47:34.849746700Z","log":{"level":"INFO","logger":"http.access"},"process":{"pid":4242,"thread":{"name":"main"}},"service":{"name":"flight-reservations","version":"dev","environment":"local","node":{"name":"res-7f9c"}},"message":"Petición atendida","actorRef":"f6371e939ac5","correlationId":"eebe99d0-e531-4754-87b4-209ba58bdd09","event":"http.request","http":{"request":{"method":"PUT"},"response":{"status_code":409}},"route":"/api/v1/reservas/{id}","outcome":"client_error","duration_ms":35,"operation":"modify","error":{"code":"RESERVA_CANCELADA"},"reservationId":"1","ecs":{"version":"8.11"}}
```

**`reservation.created`**

```json
{"@timestamp":"2026-11-07T21:49:51.313503Z","log":{"level":"INFO","logger":"com.example.reservations.application.service.ReservationService"},"process":{"pid":4242,"thread":{"name":"http-nio-auto-1-exec-1"}},"service":{"name":"flight-reservations","version":"dev","environment":"local","node":{"name":"res-7f9c"}},"message":"Reserva creada","actorRef":"23474784b606","correlationId":"4fc615e1-ba29-41ef-8ccd-91dbd15c4595","event":"reservation.created","reservationId":1,"version":0,"messageId":"efd7a00c-415e-4559-bfcc-61df29169cc6","ecs":{"version":"8.11"}}
```

**`reservation.modified`**

```json
{"@timestamp":"2026-11-07T21:50:06.228268400Z","log":{"level":"INFO","logger":"com.example.reservations.application.service.ReservationService"},"process":{"pid":4242,"thread":{"name":"http-nio-auto-1-exec-47"}},"service":{"name":"flight-reservations","version":"dev","environment":"local","node":{"name":"res-7f9c"}},"message":"Reserva modificada","actorRef":"23474784b606","correlationId":"88177cfb-d3d1-4b0f-9704-b79f85dc8b98","event":"reservation.modified","reservationId":1,"version":1,"messageId":"332d6c75-8398-4aa6-865a-82555e09f558","ecs":{"version":"8.11"}}
```

**`reservation.cancelled`**

```json
{"@timestamp":"2026-11-07T21:50:06.576136800Z","log":{"level":"INFO","logger":"com.example.reservations.application.service.ReservationService"},"process":{"pid":4242,"thread":{"name":"http-nio-auto-1-exec-31"}},"service":{"name":"flight-reservations","version":"dev","environment":"local","node":{"name":"res-7f9c"}},"message":"Reserva cancelada","actorRef":"23474784b606","correlationId":"615a1edb-442f-4586-bae9-60618276fce9","event":"reservation.cancelled","reservationId":1,"version":2,"messageId":"b135d687-9560-4fa4-82da-16f51f8ee2e5","ecs":{"version":"8.11"}}
```

**`reservation.replayed`**

```json
{"@timestamp":"2026-11-07T21:50:14.976028300Z","log":{"level":"INFO","logger":"com.example.reservations.application.service.ReservationService"},"process":{"pid":4242,"thread":{"name":"http-nio-auto-1-exec-26"}},"service":{"name":"flight-reservations","version":"dev","environment":"local","node":{"name":"res-7f9c"}},"message":"Alta repetida con la misma clave; se devuelve la reserva existente","actorRef":"23474784b606","correlationId":"6076321a-8059-406b-b727-3cb839438c79","event":"reservation.replayed","reservationId":1,"version":0,"ecs":{"version":"8.11"}}
```

**`security.rejected`**

```json
{"@timestamp":"2026-11-07T21:48:12.200058400Z","log":{"level":"INFO","logger":"security.audit"},"process":{"pid":4242,"thread":{"name":"main"}},"service":{"name":"flight-reservations","version":"dev","environment":"local","node":{"name":"res-7f9c"}},"message":"Petición rechazada","actorRef":"a91eed02b3af","correlationId":"86a6c52f-3776-4338-a97f-21bb09559d9d","event":"security.rejected","status":401,"reason":"invalid_or_missing_token","ecs":{"version":"8.11"}}
```

**`dependency.call`**

```json
{"@timestamp":"2026-11-07T21:47:37.012926100Z","log":{"level":"WARN","logger":"dependency.catalog"},"process":{"pid":4242,"thread":{"name":"pool-18-thread-2"}},"service":{"name":"flight-reservations","version":"dev","environment":"local","node":{"name":"res-7f9c"}},"message":"Una carga compartida del catálogo falló","event":"dependency.call","dependency":"catalog","outcome":"shared_timeout","loadedBy":"none","errorClass":"TimeoutException","ecs":{"version":"8.11"}}
```

**`circuit.transition`**

```json
{"@timestamp":"2026-11-07T21:48:01.843381100Z","log":{"level":"WARN","logger":"resilience.circuit"},"process":{"pid":4242,"thread":{"name":"main"}},"service":{"name":"flight-reservations","version":"dev","environment":"local","node":{"name":"res-7f9c"}},"message":"Circuito abierto","correlationId":"none","event":"circuit.transition","circuit":"catalog","from":"CLOSED","to":"OPEN","failure_rate":80.0,"slow_rate":0.0,"ecs":{"version":"8.11"}}
```

**`degraded.response`**

```json
{"@timestamp":"2026-11-07T21:48:03.901035800Z","log":{"level":"WARN","logger":"resilience.fallback"},"process":{"pid":4242,"thread":{"name":"main"}},"service":{"name":"flight-reservations","version":"dev","environment":"local","node":{"name":"res-7f9c"}},"message":"Respuesta degradada: existencia del aeropuerto servida con dato viejo","event":"degraded.response","dependency":"catalog","reason":"saturated","ecs":{"version":"8.11"}}
```

**`messaging.consume`**

```json
{"@timestamp":"2026-11-07T21:49:56.500586400Z","log":{"level":"INFO","logger":"com.example.reservations.infrastructure.adapter.out.persistence.JdbcNotificationInbox"},"process":{"pid":4242,"thread":{"name":"main"}},"service":{"name":"flight-reservations","version":"dev","environment":"local","node":{"name":"res-7f9c"}},"message":"Mensaje recibido","event":"messaging.consume","messageId":"520c2a05-4617-47f3-863d-dfb32feb2a8a","messageType":"reservation.created","outcome":"accepted","ecs":{"version":"8.11"}}
```

**`messaging.rejected`**

```json
{"@timestamp":"2026-11-07T21:49:56.538685300Z","log":{"level":"WARN","logger":"com.example.reservations.infrastructure.adapter.out.persistence.JdbcNotificationInbox"},"process":{"pid":4242,"thread":{"name":"main"}},"service":{"name":"flight-reservations","version":"dev","environment":"local","node":{"name":"res-7f9c"}},"message":"Mensaje en cuarentena","event":"messaging.rejected","messageId":"520c2a05-4617-47f3-863d-dfb32feb2a8a","reason":"DELIVERY_FAILED","ecs":{"version":"8.11"}}
```

**`error.unexpected`**

```json
{"@timestamp":"2026-11-07T21:47:34.684972800Z","log":{"level":"ERROR","logger":"com.example.reservations.infrastructure.adapter.in.rest.ReservationExceptionHandler"},"process":{"pid":4242,"thread":{"name":"main"}},"service":{"name":"flight-reservations","version":"dev","environment":"local","node":{"name":"res-7f9c"}},"message":"Error interno de reserva","actorRef":"f6371e939ac5","correlationId":"2b3001fa-7a0f-4865-98dd-48ded5267ff8","event":"error.unexpected","errorClass":"org.springframework.jdbc.BadSqlGrammarException","rootCause":"java.sql.SQLException","frames":["com.example.reservations.infrastructure.adapter.in.rest.ReservationControllerTest.databaseAvailabilityFailuresOnReadsAreUnavailableNotInternalErrors(ReservationControllerTest.java:225)","jdk.internal.reflect.DirectMethodHandleAccessor.invoke(DirectMethodHandleAccessor.java:103)","java.lang.reflect.Method.invoke(Method.java:580)","org.junit.platform.commons.util.ReflectionUtils.invokeMethod(ReflectionUtils.java:775)","org.junit.platform.commons.support.ReflectionSupport.invokeMethod(ReflectionSupport.java:479)","org.junit.jupiter.engine.execution.MethodInvocation.proceed(MethodInvocation.java:60)"],"ecs":{"version":"8.11"}}
```

**`request.deadline`**

```json
{"@timestamp":"2026-11-07T21:47:34.383482Z","log":{"level":"WARN","logger":"com.example.reservations.infrastructure.adapter.in.rest.ReservationExceptionHandler"},"process":{"pid":4242,"thread":{"name":"main"}},"service":{"name":"flight-reservations","version":"dev","environment":"local","node":{"name":"res-7f9c"}},"message":"Plazo de la petición agotado","actorRef":"f6371e939ac5","correlationId":"3e12e16e-6d4a-4bd0-8e87-3a69fd63da41","event":"request.deadline","ecs":{"version":"8.11"}}
```

**`task.failed`**

```json
{"@timestamp":"2026-11-07T21:47:36.360308800Z","log":{"level":"WARN","logger":"messaging.scheduler"},"process":{"pid":4242,"thread":{"name":"main"}},"service":{"name":"flight-reservations","version":"dev","environment":"local","node":{"name":"res-7f9c"}},"message":"Falló una etapa del ciclo de mensajería","correlationId":"11b8b26e-24ee-4490-92d7-f18f13ffe155","event":"task.failed","task":"worker","category":"defect","errorClass":"IllegalStateException","ecs":{"version":"8.11"}}
```

**`app.started`**

```json
{"@timestamp":"2026-11-07T21:47:31.756657900Z","log":{"level":"INFO","logger":"security.config"},"process":{"pid":4242,"thread":{"name":"main"}},"service":{"name":"flight-reservations","version":"dev","environment":"local","node":{"name":"res-7f9c"}},"message":"reservations.security.actor-ref-key no está configurada: actorRef cambia entre reinicios e instancias","correlationId":"startup","event":"app.started","ecs":{"version":"8.11"}}
```

**`app.stopping`** — sin registro JSON en la suite. Campos fijados por `LifecycleLogger` (INFO, `correlationId=shutdown`; el apagado cierra el contexto antes de que la prueba pueda capturarlo).

**`messaging.publish`** — sin registro JSON en la suite. Campos fijados por `MessagingLogContextTest` (DEBUG: `messageId`, `messageType`, `attempt`, `destination`).

**`messaging.deliver`** — sin registro JSON en la suite. Campos fijados por `MessagingLogContextTest` (DEBUG: `messageId`, `messageType`, `attempt`).

**`messaging.dead`** — sin registro JSON en la suite. Campos fijados por `MessagingLogContextTest.aMessageThatExhaustsItsAttempts…` (ERROR: `messageId`, `messageType`, `attempt`, `reason`).

**`messaging.poisoned`** — sin registro JSON en la suite. Campos fijados por `RabbitMessagingIT.aMessageThatAlwaysFailsOutsideInfrastructure…` (WARN: `messageId`, `messageType`, `errorClass`).

**`messaging.unroutable`** — sin registro JSON en la suite. Campos fijados por `RabbitMessagingIT.anEventWithoutAnyBoundQueue…` (WARN: `routingKey`, `messageId`).

## 4. Métricas finales

La columna "alerta asociada" se calculó leyendo las reglas versionadas (`docs/ops/*.yml`); "—" significa que la lee un panel de Grafana (`EveryCustomMetricHasAConsumerTest` impide que quede una sin consumidor).

| Métrica | Tipo | Etiquetas | Qué pregunta responde | Alerta asociada |
| --- | --- | --- | --- | --- |
| `http.server.requests` | timer + histograma | method, uri (plantilla), status, outcome, exception, error_code, operation | ¿Latencia, volumen y tasa de error por operación de negocio (alta, consulta, listado, cambio, cancelación)? | ErroresEnEscrituras, ErrorInterno500, LatenciaDelPostAlta |
| `reservations.errors` | contador | codigo (≈ 16) | ¿Qué errores recibe la API y por qué causa (versión, idempotencia, permisos, dependencia)? | — |
| `reservations.events.recorded` | contador | type (created, modified, cancelled) | ¿Cuántas reservas por minuto se escriben de verdad en la base? | — |
| `reservations.idempotency.hits` | contador | — | ¿Cuántos clientes repiten un alta con la misma clave? | — |
| `reservations.request.stage` | timer + histograma | stage (reads, catalog, write) | ¿Qué tramo del plazo consume una petición? | — |
| `reservations.request.catalog_calls` | resumen | — | ¿Cuántas ciudades llegan al origen por cada alta? | — |
| `reservations.responses.degraded` | contador | source | ¿Qué parte de las respuestas salió degradada (una vez por respuesta)? | — |
| `reservations.catalog.calls` | timer + histograma | outcome (9 valores) | ¿Cuánto tarda el catálogo y cómo responde? | — |
| `reservations.catalog.fallback` | contador | reason | ¿Cuántas consultas se sirvieron con dato viejo? | CatalogoSirviendoDatoViejo |
| `reservations.catalog.unavailable` | contador | kind | ¿Por qué no estuvo disponible el catálogo? | — |
| `reservations.catalog.client_error` | contador | status (HTTP del proveedor) | ¿Rechaza el proveedor nuestra integración (credencial, ruta, contrato)? | CatalogoRechazaLaIntegracion |
| `reservations.deadline.exceeded` | contador | — | ¿Cuántas peticiones agotan su plazo? | PlazoDePeticionAgotado |
| `reservations.persistence.unavailable` | contador | operation (read, write), category | ¿Falla la base, al leer o al escribir, y de qué manera? | BaseDeDatosNoDisponible |
| `reservations.security.rejected` | contador | status (401, 403, 408, 413, 429, 503) | ¿Se rechazan clientes? ¿Está caído el emisor de identidad? | IdPNoDisponible, AutenticacionAnomala |
| `reservations.security.jwks.healthy` | gauge | — | ¿Se pueden descargar las claves del emisor? | JwksSinRefrescar |
| `reservations.security.jwks.refresh_failures` | contador | category | ¿Por qué fallan las descargas de claves? | — |
| `reservations.health.up` | gauge | component (db) | ¿Responde la base aunque no haya tráfico? | SaludDeBaseDeDatos |
| `reservations.circuit.state` | gauge | dependency | ¿Qué circuitos están abiertos? | CircuitoAbierto |
| `reservations.circuit.transitions` | contador | dependency, from, to | ¿Un circuito oscila? | CircuitoOscilando |
| `reservations.circuit.rejected` | contador | dependency | ¿Cuántas llamadas rechaza un circuito abierto? | — |
| `reservations.circuit.failure_rate / slow_call_rate` | gauge | dependency | ¿Qué tan cerca está un circuito de abrirse? | — |
| `reservations.retry.attempts / exhausted / recovered` | contador | dependency | ¿Los reintentos curan o se agotan? | ReintentosAgotados |
| `reservations.cache.* (hits, misses, errors, evictions, invalidations, local_fallback, size)` | contador / gauge | — | ¿Qué tan eficaz es la caché de aeropuertos? | — |
| `reservations.messaging.pending / oldest.seconds / dispatched / failed / dlq.size / sample.epoch` | gauge | — | ¿Cuánto hay sin publicar, desde cuándo, y cuántos mensajes muertos o en revisión? | OutboxAtrasado |
| `reservations.messaging.published` | contador | type, outcome | ¿El broker publica? | — |
| `reservations.messaging.dead` | contador | reason | ¿Cuántos mensajes se envían a dead letter y por qué? | — |
| `reservations.messaging.consumed` | contador | type, outcome (accepted, superseded, duplicate, quarantined) | ¿Qué pasa con lo que llega al inbox? | — |
| `reservations.messaging.quarantined` | contador | reason | ¿Por qué se pone un mensaje en cuarentena? | MensajeEnCuarentena |
| `reservations.messaging.delivery.latency` | timer + histograma | type | ¿Cuánto tarda un evento desde que ocurre hasta que se entrega (lag de extremo a extremo)? | — |
| `reservations.messaging.unroutable / consumer.poisoned` | contador | — | ¿Hay mensajes sin cola o venenosos? | MensajeVenenoso |
| `reservations.messaging.consumer.failures / tick.failures` | contador | category (+ stage) | ¿Qué etapa de la mensajería falla y de qué manera? | CicloDeMensajeriaFallando |
| `reservations.scheduler.duration` | timer | task (5) | ¿Se alarga un ciclo programado? | — |

Etiquetas comunes de toda métrica: `application`, `env`. Ninguna etiqueta toma un id de reserva, de usuario, un código de ciudad ni un mensaje de error; las que parecen abiertas están acotadas por construcción (`uri` es la plantilla de MVC; `category` y `operation` son enumeraciones). La excepción declarada es `reservations.catalog.client_error{status}`: el estado HTTP del proveedor (≈ 100 valores posibles).

## 5. Mapa de trazabilidad final

Cada salto del camino de un `POST /api/v1/reservas` y cómo viaja el `correlationId`.

| # | Salto | Cómo viaja el `correlationId` | Verificado por |
| --- | --- | --- | --- |
| 1 | Frontend → API | El cliente **puede** enviar `X-Request-ID` (o `X-Correlation-Id`) con un UUID canónico y la API lo usa; si no, la API genera uno y lo devuelve en `X-Request-ID`. Cualquier otro valor se ignora | `RequestSafetyFilterAccessLogTest`, `ObservabilityIT.aRequestWithAKnownId…` |
| 2 | Filtro externo → filtro interno → seguridad | MDC abierto en el primer filtro; el interno lo hereda; los rechazos (401/403/429/413/408/503) lo llevan | `ObservabilityIT`, `RequestSafetyFilterAccessLogTest` |
| 3 | Controlador → servicio → `reservation.*` | Mismo hilo: MDC | `ObservabilityIT` |
| 4 | **Llamada al catálogo** | Cabecera `X-Request-ID` con el mismo UUID; los registros locales de la llamada llevan el MDC. Con una carga compartida, cada petición que esperaba deja su registro con `loadedBy` | `ObservabilityIT.theCatalogReceivesTheRequestId…`, `CachingAirportCatalogSharedFailureLogTest` |
| 5 | Escritura + evento en el outbox | El `payload.correlationId` del evento **es** el de la petición | `ObservabilityIT.aRequestWithAKnownId…` |
| 6 | Despachador (ciclo de la tarea) | El ciclo abre un UUID propio; por mensaje, `LogContext.with(correlationId)` repone el del evento y lo restaura | `MessagingLogContextTest`, `MessagingSchedulerTest` |
| 7 | Broker | Dentro del cuerpo JSON del mensaje (no en las propiedades AMQP) | `RabbitMessagingIT.theCorrelationOfTheOriginatingRequestCrosses…` |
| 8 | Consumidor → inbox → trabajador | `LogContext.with(event.correlationId())` tras decodificar; el almacén registra el resultado bajo ese id | `RabbitMessagingIT`, `PostgresPersistenceIT.everyOutcomeOfReceivingAMessage…` |
| 9 | Aislamiento de un mensaje venenoso o sin cola | El registro nombra el mensaje (`messageId`, tipo) y abre **su** correlación | `RabbitMessagingIT` |
| 10 | Transición automática de un circuito | La de la petición que la provoca; si no hay, `none` | `ResilienceConfigurationTest.aTransitionOutsideAnyRequest…` |
| 11 | Hilos propios | Ninguno (`grep` de ejecutores en `src/main`): nada se pierde al cambiar de hilo | auditoría `docs/20` §4 |

## 6. Hallazgos que no se remedian en este paso

| Pendiente | Motivo | Qué haría falta |
| --- | --- | --- |
| **Trazas distribuidas** | El diseño (`docs/19` §5) las pospuso con disparadores explícitos: un solo proceso, una dependencia síncrona y el `correlationId` ya cose el camino | Se cumple alguno de los disparadores. **Puntos de extensión escritos:** `config/AirportProviderConfiguration` (el interceptor que hoy añade `X-Request-ID` es donde iría `traceparent`), `logging/Correlation` (el ECS ya sabe poner `trace.id` si el MDC trae `traceId`), `application/messaging/IntegrationEvent` y `outbox_message.payload` (donde viajaría el contexto) y `RabbitEventPublisher` (propiedades AMQP). La API de `Observation` de Micrometer permitiría convertir los tramos actuales en spans solo con añadir el puente |
| **Purga del outbox** sin rastro | Es un script SQL de mantenimiento (`scripts/messaging-retention.sql`), no una tarea de la aplicación | Convertirla en una tarea programada con su ciclo, `task.run` y una métrica de filas borradas |
| **Un id propio del cliente es suplantable** | Se acepta cualquier UUID válido: un cliente puede reutilizar el de otra petición y mezclar registros. Es correlación, **no** autoridad: ningún control de seguridad depende de ese id | Si importara, unirlo al `actorRef` en las búsquedas, o generar siempre uno propio y exponer el del cliente como un campo aparte |
| **`X-Request-ID` de entrada sin declarar en el OpenAPI** | El contrato no describe el comportamiento nuevo | Declarar la cabecera de petición y subir la versión del contrato |
| **Redacción solo en el formateador JSON** | Otro appender no la tendría; solo conoce los secretos presentes al arrancar el registro | No añadir otros appenders sin aplicar la misma red |
| **Registros de librerías** (Tomcat, Hibernate, Flyway) | Sin `event` ni correlación por naturaleza; Flyway sigue escribiendo host, base y esquema al INFO | Silenciar o filtrar ese logger si la topología es sensible |
| **Umbrales de alerta sin medición real**, **sin Alertmanager** en local | Enrutar a una persona no se puede probar gratis | Una semana de tráfico real y un destino de notificación |
| **Dos instancias a la vez** | No se probó | Una prueba con dos instancias y el mismo broker |

## 7. Comandos de verificación

```bash
# Entorno: PostgreSQL (y, opcionalmente, Redis, RabbitMQ y el catálogo de demostración)
docker compose up -d postgres
./mvnw spring-boot:run -Dspring-boot.run.profiles=local        # consola legible; JSON en logs/reservations.json

# Métricas, tableros y logs (perfiles opcionales y gratuitos)
docker compose --profile observability up -d                    # Prometheus :9091 y Grafana :3000
docker compose --profile observability --profile observability-logs up -d   # + Loki y Alloy

# Build y pruebas (levanta PostgreSQL, Redis y RabbitMQ en Docker y corre todo, incluidas las reglas de alerta con promtool)
powershell -ExecutionPolicy Bypass -File scripts/docker-dev.ps1 Test
./mvnw test                                                      # solo las unitarias (incluye el escáner de secretos)

# Un pedido con un id conocido, seguido de punta a punta (alta -> registros -> evento del outbox)
./mvnw -Pintegration -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dit.test='ObservabilityIT#aRequestWithAKnownId*' verify
#   a mano contra la API: curl -H "Authorization: Bearer <token>" -H "X-Request-ID: 0b8e1c7a-5d3f-4a8e-9b21-7c6d5e4f3a21" ...
#   y en el archivo local:  jq 'select(.correlationId=="0b8e1c7a-5d3f-4a8e-9b21-7c6d5e4f3a21")' logs/reservations.json
#   y en Loki (Grafana > Explore): {service_name="flight-reservations"} | json | correlationId="0b8e1c7a-5d3f-4a8e-9b21-7c6d5e4f3a21"

# Que no haya PII ni secretos en la salida: es parte del build. Falla con la categoría y el desplazamiento del hallazgo, nunca con el valor.
./mvnw test                                  # NoSecretsInTestOutputListener escanea la salida de toda la ejecución
./mvnw test -Dnosecrets.scan=false           # solo para depurar una prueba que imprime a propósito
```

## 8. Volumen

Medido con la aplicación y PostgreSQL reales (`ObservabilityIT`): una línea de acceso mide **569–619 bytes**.

| Operación | Líneas `INFO` | Bytes aprox. | Antes de las etapas 19–21 |
| --- | --- | --- | --- |
| `POST` (alta) | **2** en la API (`reservation.created` + `http.request`) y **1** en el consumidor (`messaging.consume`) = **3** | ≈ 1,7 KB | 2 líneas de acceso, sin el hecho de negocio |
| `PUT` / `DELETE` | igual: 3 | ≈ 1,7 KB | 2 |
| `GET` correcto y rápido | **0** (1 línea `DEBUG`, apagada) | 0 | 2 |
| `GET` rechazado (4xx) | a lo sumo 1 cada 10 s por actor, ruta y estado, con `suppressed` | acotado | 2 por intento |
| Relé del outbox en régimen normal | **0 por hora** (se registra por mensaje y solo si falla) | 0 | 0 |
| Peor caso (broker y base caídos a la vez) | ≤ ~420 por hora y por instancia (derivado de los intervalos de las líneas con límite: 1/min por clave) | ≈ 250 KB/h | — |

**Crecimiento y compensación.** Una escritura pasó de 2 a 3 líneas (se añade el hecho de negocio y el recibido por el consumidor). Para compensarlo: el acceso a un `GET` correcto bajó a `DEBUG` (de 2 líneas a 0); la consulta al catálogo que sale bien no se registra (8 líneas por reserva con 8 ciudades, que habría costado el enfoque ingenuo); `messaging.publish` y `messaging.deliver` van a `DEBUG`; los 4xx de lectura tienen límite; y los fallos de dependencia repiten una línea por minuto. Con 10 peticiones/s (20 % escrituras) son 2 escrituras/s × 3 líneas ≈ 6 líneas/s ≈ 3,5 KB/s ≈ 13 MB/hora ≈ **0,32 GB/día**, frente a ≈ 2,2 GB/día con un `INFO` por consulta al catálogo. Estimación con supuestos, no medida en producción.

> **Corrección a `docs/19` §12.3.** Allí se escribió "0,63 líneas/s ≈ 38 MB/hora ≈ 0,9 GB/día" para este mismo supuesto: 0,63 es el promedio de líneas **por petición**, no por segundo. Con 10 peticiones/s son 6,3 líneas/s y ≈ 0,32 GB/día. Ya está corregido allí.
