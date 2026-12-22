# 19 — Diseño de la observabilidad: logging estructurado, métricas y trazas

Estado: **implementado y verificado** (2026-11-07). Las secciones 0–11 son el diseño tal como se aprobó; **§12 recoge lo que la ejecución real cambió o confirmó** y manda sobre ellas donde difieran.
Fecha: 2026-11-07. Se diseñó contra el repositorio real (ver §0), no contra el requerimiento.

Convenciones de este documento: **MEDIDO** = lo vi en el código o en una ejecución; **VERIFICADO** = lo comprobé en los jars del proyecto; **INFERIDO** = razonado, sin ejecutarlo todavía (se lista en §10 con la prueba que lo confirma).

---

## 0. Diferencias entre el requerimiento y el repositorio (decisiones, no omisiones)

El requerimiento describe un sistema parecido pero no idéntico. Estas son las diferencias que cambian el diseño; las demás (paquete `com.ejemplo` / `com.example.reservations`, ruta `/v1/reservations` / `/api/v1/reservas`) son nombres.

| El requerimiento dice | El repositorio tiene (MEDIDO) | Consecuencia para el diseño |
| --- | --- | --- |
| `CorrelationIdFilter`, cabecera `X-Correlation-Id`, MDC con `correlationId` y `clientIp` | **No existe.** Hay `RequestSafetyFilter`, que genera siempre un UUID propio, lo pone en la cabecera `X-Request-ID` y en un atributo de la petición (`security.requestId`). **Ignora** el valor que mande el cliente. **No usa MDC en ninguna parte** (`MDC` no aparece en `src/main`) | El MDC se **crea**, no se conserva. Se mantiene la decisión de no aceptar el id del cliente (evita suplantación e inyección en logs) |
| El correlation id viaja por la mensajería | `IntegrationEvent.correlationId` existe, pero `ReservationPersistenceAdapter` le pasa **`savedEvent.eventId()`**: es el id del evento, **no el de la petición**. Quien consuma el mensaje no puede enlazarlo con la petición HTTP que lo originó | Hay que cablear de verdad el id de la petición al evento. El campo ya existe en el contrato (UUID) y el id de petición es un UUID: **no hace falta migración ni subir `schemaVersion`** |
| `PiiMasker`, `LogSanitizer` | **No existen.** Hoy los datos personales no llegan a los logs **por construcción** (los mensajes llevan tipos de excepción, nunca mensajes ni datos de pasajeros) | No se inventa un enmascarador. Con JSON el problema que resolvía `LogSanitizer` (saltos de línea) desaparece por el escapado del formato. Se añade una **prueba con valores canario** que impide regresiones (§3) |
| `JdbcAuditTrailAdapter` | El rastro de auditoría es la tabla `reservation_security_audit` (V3), escrita por `ReservationPersistenceAdapter` **en la misma transacción** que la reserva | Se conserva sin tocar: es la fuente de verdad de "quién hizo qué"; el log nunca la sustituye |
| Métricas `reservations.outbox.*`, `reservations.messaging.consumed`, `reservations.security.pii`, `reservations.cache.gets/puts` | **No existen con esos nombres.** Existen las de §4.1 (ver inventario): `reservations.messaging.{pending,oldest.seconds,dispatched,failed,dlq.size,sample.epoch}` y `reservations.cache.{hits,misses,errors,evictions,invalidations,size,local_fallback}`, más las de resiliencia de la etapa 18 | El catálogo parte del inventario real |
| No hay registry de Prometheus ni alertas | **Sí hay**: `micrometer-registry-prometheus` en el `pom.xml`, `/actuator/prometheus`, y `docs/ops/resilience-alerts.yml` con 11 reglas (etapa 18) | Se **extiende**, no se parte de cero |
| Actuator en un puerto propio (`MANAGEMENT_PORT: 9090`) con endpoints `outbox` y `messaging-dlq` | **Mismo puerto que la API** (no hay `management.server.port`); expone `health,info,metrics,prometheus`; `/actuator/**` exige el scope `operations:read` (sólo `health` es público). **No existen** `OutboxEndpoint` ni `DeadLetterEndpoint` | Con el puerto compartido y un JWT obligatorio, **Prometheus no puede recolectar** sin un token (ya listado como no probado en `docs/18` §5). Se propone el puerto de gestión separado (§7.1), que es lo que el requerimiento da por hecho |
| Cuatro hechos: `created`, `confirmed`, `modified`, `cancelled` | El contrato acepta `reservation.confirmed` y la cola está enlazada a esa clave, pero **no hay operación de confirmar**: `savedEvent.type()` sólo tiene `CREATED`, `MODIFIED`, `CANCELLED` | Se diseña para los tres que existen; si se añade "confirmar", se agrega un valor a la etiqueta `type` (ya acotada) |
| Dead letters: "cola de espera y dos dead letters" | Una cola (`QUEUE`), un exchange de muertos y la tabla `outbox_message` con `destination IN ('EVENT','DEAD')`; la métrica `reservations.messaging.dlq.size` | Las alertas y métricas usan lo que hay |
| Cliente al catálogo con métricas HTTP de cliente | `RestClient.builder()` **estático** (`AirportProviderConfiguration`): no pasa por el `RestClient.Builder` de Spring, así que **no emite `http.client.requests`** y no propagaría contexto de traza | Hay que medir el catálogo con un `Timer` propio (§4.2) y, si algún día hay trazas, inyectar el builder (§5) |
| `health` de `redis` y `rabbit` apagados | `management.health.redis.enabled=false`. No hay indicador de `rabbit` activo (no está el starter AMQP: se usa el cliente `amqp-client` directo) | Coherente: ninguna dependencia opcional saca la instancia de rotación |

### 0.1 Estado actual de la observabilidad (la línea de base)

**Logs (MEDIDO, `grep` de `src/main`).** 15 llamadas de log en 10 archivos. Todas usan texto interpolado (`"...; tipo=" + kind`) salvo las de `ThrottledLog`, `ResilienceConfiguration` y `RequestSafetyFilter`, que usan marcadores `{}`. No hay `logback-spring.xml`. Lo que hoy deja rastro:

| Hecho | ¿Deja log? | Dónde |
| --- | --- | --- |
| Cada petición | **Dos** líneas `INFO` (`stage=ingress` y `stage=authenticated`) con `requestId actorRef operation resource status` | `RequestSafetyFilter:100` |
| Rechazo 401/403/413/429/503 | Una línea `INFO` `rejectedStatus=…` **más** las dos de arriba | `SecurityProblems:13` |
| Alta / modificación / cancelación de una reserva | **Ninguno.** Sólo la fila de auditoría en base y las dos líneas HTTP genéricas | — |
| Mensaje a dead letter por el despachador (agotó reintentos) | **Ninguno** (sólo sube `messaging.failed`) | `OutboxDispatcherService` no loguea |
| Mensaje venenoso aislado por el consumidor | `WARN` con límite de frecuencia | `MessagingConfiguration:53` |
| Circuito abre / se cierra | `WARN` / `INFO` | `ResilienceConfiguration:98,101` |
| Error 500 | `ERROR` con **nombres de clase** (nunca mensaje) | `ReservationExceptionHandler:107` |
| Tareas programadas y consumidor | `WARN` con límite de frecuencia, **sin id de correlación** | `MessagingScheduler`, `MessagingConfiguration` |

**Dos defectos de la línea base que el diseño corrige:**

1. `actorRef` es `SHA-256(emisor|sub)` **sin sal**. Un `sub` de baja entropía (un número, un email) se invierte con un diccionario. Es mejor que el `sub` en claro, pero no es anónimo. Se propone HMAC con clave de configuración (§3).
2. Dos líneas `INFO` por petición para decir lo mismo: duplican el volumen de acceso sin añadir información (§8).

**Métricas (MEDIDO).** 31 nombres propios (inventario en §4.1) más lo que Spring Boot publica solo. **`http.server.requests` no está confirmada en ejecución** (INFERIDO de la autoconfiguración de Actuator + MVC; la primera tarea de §9 la verifica con un test).

---

## 1. Esquema de logging estructurado

### 1.1 Decisión de formato

**Formato ECS (Elastic Common Schema) con el soporte nativo de Spring Boot 3.5; sin dependencias nuevas.**

- VERIFICADO en `spring-boot-3.5.16.jar`: existen `logging.structured.format.console`, `logging.structured.format.file`, `logging.structured.ecs.service.{name,environment,version,node-name}`, `logging.structured.json.{add,include,exclude,rename,context.*}` y `logging.structured.json.stacktrace.{printer,root,max-length,max-throwable-depth,include-common-frames,include-hashes}`.
- Por qué ECS y no `logstash`: ECS trae `service.name`, `service.environment` y `service.node.name` como campos propios y nombra `log.level`, `log.logger`, `process.thread.name`, `error.*` y `trace.id`/`span.id` de forma que, si algún día hay trazas, el log ya las enlaza sin cambiar el esquema.
- Por qué no `logstash-logback-encoder`: es una dependencia más que mantener para algo que el framework ya hace.
- Los datos de cada evento se escriben con la API fluida de SLF4J 2 (`log.atInfo().addKeyValue("reservationId", id).log("Reserva creada")`), que **no depende de Logback**: `application` puede usarla sin conocer el formato (restricción de arquitectura). INFERIDO: que el formateador ECS de 3.5.16 vuelque los pares clave-valor como campos de primer nivel; la prueba de §9 paso 1 lo confirma antes de construir nada encima.

**Regla que sustituye al "mensaje interpolado":** el `message` es una **frase constante** (sin datos). Todo dato va en un campo. El campo `event` es el nombre estable que se consulta; el `message` es sólo para humanos.

### 1.2 Campos obligatorios (en todos los registros)

> **Medido en la implementación:** el formato ECS de Spring Boot 3.5.16 emite los nombres con punto **anidados** (`"log":{"level":"INFO"}`, `"http":{"request":{"method":"POST"}}`), no como claves planas con punto. Los nombres de esta tabla son los lógicos; en Loki se consultan con `| json` y en las pruebas con `.at("/log/level")`.

| Campo | Tipo | Oblig./Contextual | Origen | Ejemplo |
| --- | --- | --- | --- | --- |
| `@timestamp` | string ISO-8601 UTC, ms | Obligatorio | Evento de log (reloj de la JVM) | `2026-11-07T18:03:11.482Z` |
| `log.level` | string | Obligatorio | Evento de log | `WARN` |
| `log.logger` | string | Obligatorio | Nombre del logger (clase o nombre fijo) | `com.example.reservations.infrastructure.resilience.ResilienceConfiguration` |
| `message` | string, **constante** | Obligatorio | Plantilla del `log.xxx("…")` | `Circuito abierto` |
| `process.thread.name` | string | Obligatorio | Hilo que escribe | `http-nio-8080-exec-3` |
| `service.name` | string | Obligatorio | `spring.application.name` (`flight-reservations`) vía `logging.structured.ecs.service.name` | `flight-reservations` |
| `service.environment` | string | Obligatorio | Variable `ENVIRONMENT` (`local`/`staging`/`prod`) vía `logging.structured.ecs.service.environment` | `staging` |
| `service.version` | string | Obligatorio | `info.app.version` / versión del `pom.xml` | `0.0.1` |
| `service.node.name` | string | Obligatorio | Nombre de host (instancia; hay límite por instancia) | `res-7f9c` |
| `correlationId` | UUID string | **Obligatorio** (§1.4) | **MDC** | `5b0e2c0a-…` |
| `event` | string (catálogo cerrado, §1.5) | Obligatorio | Par clave-valor (`addKeyValue`) | `http.request` |
| `error.type` | string | Contextual (si hay excepción) | Clase de la excepción | `org.hibernate.TransactionException` |
| `error.stack_trace` | string | Contextual, **sólo `ERROR`** | Excepción, acotada (`stacktrace.max-length`, `root=first`) | — |

### 1.3 Campos contextuales por tipo de evento

| Tipo (`event` empieza por) | Campos | Origen |
| --- | --- | --- |
| **Petición HTTP** (`http.request`) | `http.request.method`, `route` (plantilla `/api/v1/reservas/{id}`, **nunca** la ruta con el id), `http.response.status_code`, `duration_ms`, `actorRef`, `reservationId` (si aplica), `degraded` (lista de fuentes), `catalog_calls`, `catalog_ms`, `stage` (`ingress`/`authenticated`, sólo en rechazos), `outcome` | `RequestSafetyFilter` (cierre de la petición) + contadores acumulados en `RequestBudget` |
| **Llamada saliente** (`dependency.call`) | `dependency` (`catalog`/`redis`/`broker`/`jwks`), `outcome` (`ok`/`not_found`/`client_error`/`upstream_error`/`timeout`/`circuit_open`/`saturated`/`deadline`), `duration_ms`, `attempt`, `circuit` | Decoradores del catálogo; **sólo en fallo o `DEBUG`** (§8) |
| **Circuito** (`circuit.transition`) | `circuit`, `from`, `to`, `failure_rate`, `slow_rate` | `ResilienceConfiguration` (ya existe el WARN/INFO) |
| **Evento de dominio** (`reservation.created`/`.modified`/`.cancelled`) | `reservationId`, `actorRef`, `version`, `messageId` (el id del evento) | Se escribe en `ReservationService` (`application`, por SLF4J) tras el éxito de la operación |
| **Mensajería** (`messaging.publish`, `messaging.consume`, `messaging.dead`, `messaging.poisoned`) | `messageId`, `messageType`, `attempt`, `reason`, `queue` | Despachador (`application`) y adaptadores Rabbit; el `correlationId` del mensaje se **repone en el MDC** al despachar y al consumir |
| **Tarea programada** (`task.run`, `task.failed`) | `task` (`outbox-dispatch`/`inbox-consume`/`inbox-work`/`metrics-refresh`/`purge`), `duration_ms`, `processed`, `failed` | `MessagingScheduler`; cada ciclo abre su **propio `correlationId`** (UUID nuevo) |
| **Seguridad** (`security.rejected`) | `status`, `reason` (`no_token`/`invalid_token`/`forbidden`/`rate_limit`/`body_too_large`/`body_too_slow`/`idp_unavailable`), `actorRef`, `stage` | `SecurityProblems` (con límite de frecuencia por `actorRef`+`status`) |

### 1.4 Dónde vive cada campo

- **MDC** (lo pone infraestructura y lo ve cualquier logger, incluido `application`): `correlationId` y, si hay petición, `actorRef`. Nada más: pocos campos, y de valor acotado.
- **Pares clave-valor** (`addKeyValue`): todo lo propio del evento (`event`, `reservationId`, `duration_ms`…).
- **Excepción**: `error.*` lo genera el formateador desde el `Throwable` pasado como último argumento.
- **Propiedades**: `service.*` desde `application.properties` / variables de entorno.

**Quién abre y cierra el `correlationId`** (invariante: *ningún registro sin él*):

| Origen del trabajo | Quién lo pone en el MDC | Valor | Cómo se limpia |
| --- | --- | --- | --- |
| Petición HTTP | `RequestSafetyFilter` (primer filtro del ingreso) | El UUID que ya genera hoy (el de `X-Request-ID`) | `finally` del filtro |
| Mensaje al publicarse (despachador) | `OutboxDispatcherService` pide `LogContext.with(correlationId)` por mensaje (puerto, ver abajo) | `IntegrationEvent.correlationId` (que pasa a ser el de la petición que lo originó) | Se cierra el ámbito por mensaje (`try-with-resources`) |
| Mensaje al consumirse | `NotificationConsumerService` / `NotificationWorker`, igual, por mensaje | `IntegrationEvent.correlationId` | Idem |
| Ciclo de una tarea programada | `MessagingScheduler` y `MessagingMetrics.refresh`, por ciclo | UUID nuevo por ciclo | `finally` por ciclo |
| Arranque y apagado, hilos del cliente HTTP/Redis | El formateador no puede inventarlo | Se escribe **`startup`** o **`none`** como valor literal para no dejar el campo ausente | — |

**El MDC no se toca desde `application`.** El despachador y el consumidor viven en `application` (no pueden importar `org.slf4j.MDC` sin que la regla de §9 lo prohíba) pero necesitan reponer el id por mensaje. Se resuelve con un **puerto de salida mínimo**, `application.port.out.LogContext` (`AutoCloseable with(UUID correlationId)`), cuya implementación `MdcLogContext` vive en `infrastructure/logging`. Así `application` expresa *qué* necesita ("este trabajo pertenece a esta correlación") sin conocer el MDC, Logback ni el formato.

La nota sobre "arranque": no se finge un UUID. Un valor literal reconocible (`startup`) es honesto y se filtra.

### 1.5 Catálogo cerrado de `event`

`http.request`, `security.rejected`, `reservation.created`, `reservation.modified`, `reservation.cancelled`, `reservation.replayed` (idempotencia), `dependency.call`, `circuit.transition`, `degraded.response`, `messaging.publish`, `messaging.consume`, `messaging.dead`, `messaging.poisoned`, `messaging.unroutable`, `task.run`, `task.failed`, `app.started`, `app.stopping`. Un `event` fuera de la lista falla una prueba (§9): sin catálogo cerrado los nombres se multiplican.

### 1.6 Un registro de ejemplo por tipo

Petición HTTP (alta correcta):

```json
{"@timestamp":"2026-11-07T18:03:11.482Z","log.level":"INFO","log.logger":"com.example.reservations.infrastructure.security.RequestSafetyFilter","message":"Petición atendida","process.thread.name":"http-nio-8080-exec-3","service.name":"flight-reservations","service.environment":"staging","service.version":"0.0.1","service.node.name":"res-7f9c","correlationId":"5b0e2c0a-9d57-4c9a-8a77-0f0a8d0c2b11","event":"http.request","http.request.method":"POST","route":"/api/v1/reservas","http.response.status_code":201,"duration_ms":412,"actorRef":"9f2c1a7e04b6","catalog_calls":3,"catalog_ms":290,"degraded":[]}
```

Llamada saliente fallida (catálogo):

```json
{"@timestamp":"2026-11-07T18:03:42.101Z","log.level":"WARN","log.logger":"com.example.reservations.infrastructure.adapter.out.airport.CircuitBreakingCityLookupClient","message":"Llamada al catálogo fallida","process.thread.name":"http-nio-8080-exec-9","service.name":"flight-reservations","service.environment":"staging","service.version":"0.0.1","service.node.name":"res-7f9c","correlationId":"c1d4…","event":"dependency.call","dependency":"catalog","outcome":"timeout","duration_ms":2000,"attempt":2,"circuit":"catalog"}
```

Evento de dominio:

```json
{"@timestamp":"2026-11-07T18:03:11.470Z","log.level":"INFO","log.logger":"com.example.reservations.application.service.ReservationService","message":"Reserva creada","process.thread.name":"http-nio-8080-exec-3","service.name":"flight-reservations","service.environment":"staging","service.version":"0.0.1","service.node.name":"res-7f9c","correlationId":"5b0e2c0a-…","event":"reservation.created","reservationId":"4821","version":1,"messageId":"0b8e…","actorRef":"9f2c1a7e04b6"}
```

Circuito:

```json
{"@timestamp":"2026-11-07T18:03:42.900Z","log.level":"WARN","log.logger":"com.example.reservations.infrastructure.resilience.ResilienceConfiguration","message":"Circuito abierto","process.thread.name":"http-nio-8080-exec-9","service.name":"flight-reservations","service.environment":"staging","service.version":"0.0.1","service.node.name":"res-7f9c","correlationId":"c1d4…","event":"circuit.transition","circuit":"catalog","from":"CLOSED","to":"OPEN","failure_rate":60.0,"slow_rate":0.0}
```

Mensaje a dead letter:

```json
{"@timestamp":"2026-11-07T18:10:03.221Z","log.level":"ERROR","log.logger":"com.example.reservations.application.messaging.OutboxDispatcherService","message":"Mensaje enviado a dead letter","process.thread.name":"scheduling-1","service.name":"flight-reservations","service.environment":"staging","service.version":"0.0.1","service.node.name":"res-7f9c","correlationId":"5b0e2c0a-…","event":"messaging.dead","messageId":"0b8e…","messageType":"reservation.created","attempt":5,"reason":"PERMANENT"}
```

Tarea programada:

```json
{"@timestamp":"2026-11-07T18:10:05.000Z","log.level":"WARN","log.logger":"messaging.scheduler","message":"Falló una etapa del ciclo de mensajería","process.thread.name":"scheduling-1","service.name":"flight-reservations","service.environment":"staging","service.version":"0.0.1","service.node.name":"res-7f9c","correlationId":"e7a1…","event":"task.failed","task":"outbox-dispatch","error.type":"java.lang.IllegalStateException","duration_ms":31}
```

> `correlationId` del ciclo (`e7a1…`) es **distinto** del de cualquier petición: la tarea no nace de una. Cuando la tarea despacha un mensaje concreto, el MDC pasa al `correlationId` de **ese mensaje** (el de la petición original) y vuelve al del ciclo al terminar. Así una sola búsqueda por el id de la petición recorre: petición → evento → publicación → consumo.

---

## 2. Niveles de severidad

El criterio que separa los niveles es **quién tiene que hacer algo y cuándo**, no "qué tan grave suena".

| Nivel | Qué significa aquí | Ejemplo real del código | Quién lo mira y cuándo |
| --- | --- | --- | --- |
| **ERROR** | El sistema hizo algo **incorrecto o perdió algo que no se recupera solo**: un defecto (500), un mensaje que va a dead letter y exige una persona, una escritura de auditoría que falló. **Hay que cambiar código o datos** | `ReservationExceptionHandler:107` "Error interno de reserva" (el 500); nuevo: `messaging.dead` | Desarrollo. Se revisa con una alerta por **tasa** (`ErrorInterno500`), no leyendo logs |
| **WARN** | Una **dependencia está degradada o rechazó algo y el sistema lo absorbió** (con una respuesta degradada, un 503 limpio y reintentable, un aislamiento automático). Se recupera sin intervención; si no se recupera, lo detecta una **métrica**, no la repetición del log | `ResilienceConfiguration:98` "Circuito de catálogo ABIERTO"; `ReservationExceptionHandler:53` "Base de datos no disponible" (503); `MessagingConfiguration:53` mensaje venenoso aislado; `DegradedResponses:21` respuesta degradada | Operación, **durante un incidente**. Con `ThrottledLog` (primer aviso inmediato, luego uno por minuto por clave) |
| **INFO** | Un **hecho de negocio o de ciclo de vida** que alguien querrá reconstruir: alta/modificación/cancelación, un circuito que **se recupera**, arranque/apagado, una petición de **escritura** o que **falló**, un rechazo de seguridad | `ResilienceConfiguration:101` "Circuito de catálogo: HALF_OPEN -> CLOSED"; nuevo: `reservation.created`; `RequestSafetyFilter` (línea de acceso de escrituras y de errores) | Soporte y auditoría, **después** del hecho |
| **DEBUG** | Detalle por llamada para **diagnosticar** un caso concreto: cada consulta al catálogo, acierto/fallo de caché, cada reintento | Nuevo: `dependency.call` con `outcome=ok`; la línea de acceso de un `GET` 2xx rápido | Desarrollo, **activado a propósito** (por logger, no global) y apagado en producción |
| **TRACE** | **No se usa en el código propio.** Sólo existe para los registros internos de librerías | — (`org.hibernate.orm.jdbc.bind=OFF` ya impide registrar parámetros SQL) | Nadie en producción. **Prohibido** activarlo para `org.hibernate.orm.jdbc.bind` o clientes HTTP (volcaría datos) |

**Los dos casos que el requerimiento pide distinguir** — "una dependencia que degrada y se recupera" vs "un pedido que el usuario perdió":

| Caso | Nivel | Por qué |
| --- | --- | --- |
| El catálogo falla y la petición se sirve con dato viejo (`X-Degraded`) | `WARN` | El usuario **no perdió** nada; la dependencia sí. El volumen lo cuenta la métrica |
| La base está caída y la petición recibe 503 con `Retry-After` | `WARN` | El usuario perdió *esa intento* pero **puede reintentar** y el sistema lo dice. Un defecto no es |
| Una reserva devuelve 500 | `ERROR` | El sistema **no supo** qué hacer; no hay reintento que lo arregle |
| Un evento se agotó y va a dead letter | `ERROR` | Un hecho de negocio **no llegó a quien debía** y alguien tiene que decidir |
| Una reserva se creó pero falló escribir el evento | no ocurre: reserva, evento y auditoría van en **una transacción** (MEDIDO en `ReservationPersistenceAdapter.saveWithEvent`) | — |

Una regla práctica para quien escriba un log nuevo: *si esta línea apareciera 1000 veces por minuto, ¿qué debería pasar?* Si la respuesta es "nada, ya hay una métrica" → `WARN` con `ThrottledLog`; si es "que alguien lo vea" → `ERROR`.

---

## 3. Qué se loguea y qué no; datos sensibles

### 3.1 Hechos que **sí o sí** dejan registro

| Hecho | Evento / nivel | Dónde se emite (hoy / diseño) | Hoy |
| --- | --- | --- | --- |
| Alta de reserva | `reservation.created` `INFO` | `ReservationService.create` (tras éxito) | **No existe** |
| Modificación | `reservation.modified` `INFO` | `ReservationService.modify` | **No existe** |
| Cancelación | `reservation.cancelled` `INFO` | `ReservationService.cancel` | **No existe** |
| Repetición idempotente | `reservation.replayed` `INFO` | Rama de repetición de `create` | **No existe** |
| Confirmación | — | **No hay operación de confirmar** (§0) | n/a |
| Fallo de autenticación (401), prohibido (403), límite (429), cuerpo grande/lento (413/408), IdP caído (503) | `security.rejected` `INFO` (`WARN` el 503 del IdP) | `SecurityProblems`, con `ThrottledLog` por `actorRef`+`status` | Parcial: `rejectedStatus=` sin razón |
| Apertura de circuito / recuperación | `circuit.transition` `WARN` / `INFO` | `ResilienceConfiguration` | Sí (se les añaden campos) |
| Respuesta degradada | `degraded.response` `WARN` con límite | `DegradedResponses` | Sí |
| Mensaje a dead letter (despachador) | `messaging.dead` `ERROR` | `OutboxDispatcherService` | **No existe** |
| Mensaje venenoso aislado | `messaging.poisoned` `WARN` | `MessagingConfiguration` | Sí |
| Evento sin cola enlazada | `messaging.unroutable` `WARN` | `MessagingConfiguration` | Sí |
| Petición de escritura, o con error (≥ 400), o lenta (> 1 s) | `http.request` `INFO` | `RequestSafetyFilter` | Sí, pero duplicada |
| Arranque y apagado ordenado | `app.started` / `app.stopping` `INFO` | Escuchas de ciclo de vida de Spring | **No existe** |

### 3.2 Lo que es ruido (no se registra a `INFO`)

| Ruido | Por qué | Qué lo sustituye |
| --- | --- | --- |
| Cada `GET` 2xx rápido | Es el 80 % del tráfico y no cambia nada | `http.server.requests` (métrica). Se registra a `DEBUG`; a `INFO` sólo si dura más de 1 s |
| Cada consulta al catálogo con éxito | 3–8 líneas por `POST` (el ejemplo del requerimiento) | `reservations.catalog.calls` (métrica) y los campos `catalog_calls`/`catalog_ms` en la **única** línea de la petición |
| Cada acierto/fallo de caché | Una por ciudad | `reservations.cache.hits/misses` |
| Cada reintento del catálogo | Ya hay `reservations.retry.attempts` | La métrica; el log sólo si **se agotan** |
| Cada ciclo de 5 s del despachador que no hizo nada | 17 280 líneas/día para no decir nada | Nada; `task.run` sólo cuando procesó algo o falló |
| Cada fallo repetido de una dependencia caída | Inunda | `ThrottledLog` (ya existe) + contador |
| El token, el cuerpo de la petición, el SQL con parámetros | Datos sensibles | Nunca (§3.3) |

### 3.3 Política de datos sensibles

| Dato | Tratamiento | Por qué |
| --- | --- | --- |
| Contraseñas, secretos de cliente, claves de cifrado, claves de firma | **Se omite siempre** | No hay motivo operativo que lo justifique |
| JWT completo, cabecera `Authorization`, cookies | **Se omite siempre** | Un token filtrado es una credencial viva |
| `sub` y `iss` del token | **Se omite**; se escribe `actorRef` | El `sub` identifica a una persona |
| `actorRef` | **Se escribe**, pero pasa de `SHA-256` a **`HMAC-SHA-256` con clave de configuración**, truncado a 12 hex | El hash sin sal se invierte con un diccionario si el `sub` es corto o conocido (defecto de la línea base, §0.1). La clave vive fuera del repositorio |
| Nombre, documento, fecha de nacimiento y email del pasajero | **Se omite siempre** (hoy ya no llegan por construcción) | Es el dato personal central del dominio |
| Email del usuario | **Se omite** (no se necesita en ningún log) | El `PiiMasker` del requerimiento (`an***@example.com`) no existe; omitir es más fuerte que enmascarar |
| `reservationId`, `itineraryId`, `messageId`, `correlationId` | **Se escribe** | Son identificadores internos, no personales; sirven para reconstruir. **No** son etiquetas de métrica |
| IP del cliente | **Se omite** de los logs de aplicación | La línea de acceso usa `actorRef`; la IP la conserva el proxy inverso, donde corresponde su retención |
| Cuerpo de la petición/respuesta del catálogo | **Se omite** | Puede traer datos del proveedor |
| Mensajes de excepción | **No se escriben** en el `message`; se escribe `error.type`. La traza completa sólo en `ERROR` y acotada | El mensaje de una excepción de Hibernate o de un cliente HTTP puede incluir SQL, URLs o credenciales en la URL |
| Parámetros SQL | **Se omiten** (`org.hibernate.orm.jdbc.bind=OFF`, ya configurado) | Vuelcan datos de pasajeros |

**Cómo se hace cumplir (no sólo se declara):**

1. **Prueba con valores canario** (`SensitiveDataNeverLoggedTest`): crea, modifica, cancela y falla una reserva con un nombre, un documento, un email y un JWT sembrados (`CANARIO-NOMBRE-…`), captura **toda** la salida de log y falla si aparece cualquiera. Es lo que `PiiMasker` hubiera tenido que garantizar.
2. **Último recurso en el formateador**: un `StructuredLoggingJsonMembersCustomizer` que reemplaza por `[REDACTED]` cualquier valor con forma de JWT (`eyJ…\.…\.…`) o de email. No es la defensa principal; es la red.
3. **Prueba nueva de texto sobre el código fuente**: ningún `log.*(…)` recibe `getMessage()` de una excepción (hoy se cumple por convención, no por prueba).
4. `logging.level.org.hibernate.orm.jdbc.bind=OFF` y `SqlExceptionHelper=OFF` se **conservan** y se cubren con una prueba de propiedades (como `ApplicationPropertiesTest`).

---

## 4. Catálogo de métricas

### 4.1 Lo que existe hoy (MEDIDO)

| Nombre | Tipo | Etiquetas | Fuente |
| --- | --- | --- | --- |
| `reservations.circuit.state` | gauge | `dependency` | `ResilienceConfiguration` |
| `reservations.circuit.transitions` | contador | `dependency`, `from`, `to` | idem |
| `reservations.circuit.rejected` | contador | `dependency` | idem |
| `reservations.circuit.failure_rate`, `.slow_call_rate`, `.last_transition.epoch` | gauge | `dependency` | idem |
| `reservations.retry.attempts` / `.exhausted` / `.recovered` | contador | `dependency` | idem |
| `reservations.catalog.fallback` | contador | `reason` | `DegradedResponses` |
| `reservations.catalog.unavailable` / `.client_error` | contador | `kind` | `ReservationExceptionHandler` |
| `reservations.persistence.unavailable` | contador | `type` | idem |
| `reservations.deadline.exceeded` | contador | — | idem |
| `reservations.cache.hits` / `.misses` / `.errors` / `.invalidations` / `.local_fallback` | contador | — | cachés |
| `reservations.cache.size` | gauge | — | `ResilientAirportExistenceCache` |
| `reservations.messaging.pending` / `.oldest.seconds` / `.dispatched` / `.failed` / `.dlq.size` / `.sample.epoch` | gauge | — | `MessagingMetrics` (refresco cada 10 s) |
| `reservations.messaging.consumer.failures` | contador | `type` | `MessagingConfiguration` |
| `reservations.messaging.consumer.poisoned` | contador | — | idem |
| `reservations.messaging.unroutable` | contador | — | idem |
| `reservations.messaging.tick.failures` | contador | `stage`, `type` | `MessagingScheduler` |
| `http.server.requests`, `hikaricp.*`, `jvm.*`, `process.*`, `system.*` | timer / gauge | automáticas de Boot | **INFERIDO** (autoconfiguración); §9 paso 1 lo prueba |

### 4.2 Lo que falta, por pregunta

Convención de nombres: `reservations.<área>.<qué>`, puntos en Micrometer (Prometheus los pasa a `_`); duraciones en **segundos**; histogramas con cubos alineados con los plazos de `docs/16` (§4.4).

| Pregunta | Se responde con | Existe |
| --- | --- | --- |
| ¿Cuántas reservas por minuto? | `rate(reservations_events_recorded_total{type="created"}[1m])` — cuenta **eventos confirmados en base**, no respuestas HTTP (una repetición idempotente devuelve 201 sin evento) | **Agregar** `reservations.events.recorded` |
| ¿Qué porcentaje falla? | `http.server.requests` por `method`, `uri`, `status`/`outcome`: `5xx / total` por endpoint de negocio | Automática (INFERIDO) |
| ¿Cuánto tarda el `POST`? | `http.server.requests{method="POST",uri="/api/v1/reservas"}` con **histograma** habilitado y cubos propios | Hay que **activar el histograma** (propiedad, sin código) |
| ¿En qué paso se va el tiempo del `POST`? | `reservations.request.stage` por `stage` (`reads`, `catalog`, `write`) | **Agregar** |
| ¿Cuánto tarda el catálogo? | `reservations.catalog.calls` por `outcome` | **Agregar** (no hay `http.client.requests`, §0) |
| ¿Cuántas respuestas salieron degradadas? | `reservations_catalog_fallback_total` / `http.server.requests{POST}` | Existe el numerador |
| ¿Cuánto lag tiene el outbox? | `reservations_messaging_oldest_seconds` (lo no publicado) y `reservations.messaging.delivery.latency` (de `occurredAt` a consumido: el lag real de extremo a extremo) | La primera existe; **agregar** la segunda |
| ¿Se están rechazando clientes? ¿El IdP está caído? | `reservations.security.rejected` por `status` | **Agregar** |
| ¿Los hilos y el pool aguantan? | `hikaricp.connections.pending/active/timeout`, `jvm.threads.*` | Automáticas |

### 4.3 Métricas nuevas (detalle)

| Nombre | Tipo | Etiquetas (valores) | Decisión que permite | Dónde |
| --- | --- | --- | --- | --- |
| `reservations.events.recorded` | contador | `type` ∈ {created, modified, cancelled} | Capacidad y negocio: reservas/min; detectar caída de actividad | `ReservationPersistenceAdapter` (tras el commit) |
| `reservations.idempotency.replays` | contador | — | ¿Los clientes reintentan de más? Mide lo que el POST idempotente evita | `ReservationService` vía decorador de infraestructura |
| `reservations.request.stage` | timer + histograma | `stage` ∈ {reads, catalog, write} | ¿Qué tramo del plazo de 4 s consume? ¿Hay que tocar el tramo del catálogo (2 s) o la reserva de escritura (1,25 s)? | `RequestBudget` y decorador de persistencia |
| `reservations.catalog.calls` | timer + histograma | `outcome` ∈ {ok, not_found, client_error, upstream_error, timeout, circuit_open, saturated, deadline} | Calibrar el circuito (hoy "ningún umbral proviene de medición", `docs/18` §5); decidir si el catálogo es el cuello | `BudgetedCityLookupClient` (llamada real al origen; **no** los aciertos de caché) |
| `reservations.request.catalog_calls` | resumen de distribución | — | ¿Cuántas ciudades por reserva llegan al origen? (itinerarios de hasta 8 ciudades en serie) | `RequestBudget` al cerrar la petición |
| `reservations.security.rejected` | contador | `status` ∈ {401, 403, 408, 413, 429, 503}, `stage` ∈ {ingress, authenticated} | Distinguir un ataque (401/429 altos) de una caída del IdP (503) | `SecurityProblems` |
| `reservations.messaging.published` | contador | `type`, `outcome` ∈ {ok, transient, permanent, unavailable} | ¿El broker está sano? Complementa el circuito | `OutboxDispatcherService` |
| `reservations.messaging.dead` | contador | `reason` ∈ {PERMANENT, ATTEMPTS} | Cuántos mensajes necesitan a una persona | idem |
| `reservations.messaging.consumed` | contador | `type`, `outcome` ∈ {processed, duplicate, rejected} | Idempotencia en acción; descartes | `NotificationConsumerService` |
| `reservations.messaging.delivery.latency` | timer + histograma | `type` | Lag de extremo a extremo; SLO de entrega | `NotificationWorker` (al terminar) |
| `reservations.scheduler.duration` | timer | `task` ∈ {outbox-dispatch, inbox-consume, inbox-work, metrics-refresh, purge} | Detectar un ciclo que se alarga | `MessagingScheduler` |

Etiquetas **comunes** (todas las métricas, vía `management.metrics.tags.*`): `application` (`flight-reservations`), `env`. No se añade `instance` a mano: lo agrega Prometheus al recolectar.

### 4.4 Cardinalidad

| Etiqueta | Valores posibles | Cota |
| --- | --- | --- |
| `type` | 3 (4 si se añade "confirmar") | 4 |
| `outcome` (catálogo) | 8 | 8 |
| `outcome` (publicación) | 4 | 4 |
| `outcome` (consumo) | 3 | 3 |
| `stage` | 3 | 3 |
| `status` (seguridad) | 6 | 6 |
| `task` | 5 | 5 |
| `uri` (de `http.server.requests`) | las plantillas de MVC (3–4) + `NOT_FOUND`/`UNKNOWN` | ≈ 6 |
| `method` × `status` × `outcome` | ≤ 5 × ≈ 12 | acotado por HTTP |
| **Prohibido como etiqueta** | `reservationId`, `messageId`, `correlationId`, `actorRef`, `userId`, ciudad/código IATA, `error.message`, ruta sin plantilla | — |

Cota total de series nuevas: **menos de 400** (histogramas con 10–12 cubos incluidos). Una prueba (`MetricCardinalityTest`) recorre el registro tras ejercitar cada flujo y falla si alguna etiqueta toma valores fuera de su conjunto cerrado. La ciudad no es etiqueta: son ~miles de códigos IATA; se diagnostica por log (`DEBUG`) o por traza.

**Cubos de los histogramas** (alineados con los plazos de `docs/16`): `http.server.requests` y `reservations.request.stage`: 50 ms, 100 ms, 250 ms, 500 ms, 1 s, 2 s, 3 s, 4 s, 5 s (el `POST` vence a los 4 s: el cubo de 4 s es "dentro del plazo"). `reservations.catalog.calls`: 50 ms, 100 ms, 250 ms, 500 ms, 1 s, 2 s (la lectura corta a los 2 s; 500 ms es el umbral de "lenta" del circuito). `messaging.delivery.latency`: 1 s, 5 s, 30 s, 2 min, 5 min, 10 min.

---

## 5. Trazas

### 5.1 Decisión: **todavía no**

El sistema **no necesita trazas distribuidas hoy**. Razones:

1. **Un solo proceso desplegable.** El camino de una petición es una pila de llamadas dentro de la misma JVM (filtros → controlador → servicio → decoradores → adaptador). No hay saltos entre procesos que la traza tenga que coser.
2. **Una sola dependencia remota síncrona** (el catálogo) y un broker asíncrono. Lo que una traza daría ("¿en qué tramo del `POST` se fue el tiempo?") se responde con `reservations.request.stage` y `reservations.catalog.calls`, que son más baratos y se pueden alertar (una traza no se alerta).
3. **El `correlationId` ya cose lo que hace falta** una vez cableado de verdad (§1.4, §0): petición → evento → publicación → consumo, por una sola búsqueda en los logs.
4. **Costo.** Micrometer Tracing + el puente OpenTelemetry + un backend (Tempo/Jaeger) es una pieza más que operar, y esta máquina de desarrollo tiene ~2,4 GB de RAM libres (`docs/18` §6.4). No se justifica antes de tener la pregunta.
5. **El catálogo es de un tercero.** Una traza que cruce hacia un servicio que no emite spans termina en un tramo opaco: el `traceparent` que se le envíe no cambia lo que se ve del otro lado.

### 5.2 Qué tendría que pasar para que sí

Cualquiera de estas condiciones basta; se anota cuál dispara la adopción:

| Disparador | Por qué cambia la decisión |
| --- | --- |
| El consumidor de mensajes pasa a **otro servicio desplegable** | Se pierde el "mismo proceso"; el `correlationId` sigue sirviendo, pero ya no se ve la latencia entre publicar y consumir como un tramo |
| El catálogo pasa a ser **un servicio propio** que también emita spans | La traza deja de terminar en un tramo opaco |
| Una pregunta de latencia que las métricas por tramo **no** respondan (p. ej. "este `POST` concreto de 3,8 s, ¿qué esperó?") se repite en un incidente | El detalle por petición es justo lo que dan las trazas |
| Hay más de ~3 servicios propios en la ruta de una petición | El coste de cosido manual con ids supera el de una traza |

### 5.3 Cómo se hace cuando llegue (para no rediseñarlo)

- **Instrumentación con la API de `Observation` de Micrometer, en infraestructura**, no con spans a mano. Sin puente de trazas, una `Observation` produce sólo la métrica; con el puente (`micrometer-tracing-bridge-otel`) las mismas observaciones producen spans **sin tocar el código**. Eso permite instrumentar hoy los tramos (§4.3) y que las trazas sean un paso de configuración, no de reescritura. `domain` y `application` no la usan (la restricción).
- **Span**: unidad de trabajo con inicio, fin y atributos. Spans propuestos: `http.server` (automático), `catalog.lookup` (uno por llamada al origen, **no** por acierto de caché), `db.write` (la transacción de escritura), `outbox.publish` (productor), `notification.consume` (consumidor).
- **Hacia el catálogo (HTTP)**: cabecera W3C `traceparent`. Exige inyectar el `RestClient.Builder` de Spring en lugar de `RestClient.builder()` estático (§0), porque el builder inyectado trae el interceptor de observación. La cabecera no lleva datos de negocio.
- **Hacia el consumidor (broker)**: el contexto viaja como propiedad del mensaje AMQP (`traceparent`) y, como el outbox **persiste** el mensaje antes de publicarlo, también en el JSON del mensaje en `outbox_message.payload` (el contexto de la petición ya no existe cuando el despachador corre). El span `notification.consume` se enlaza con un **link** al `outbox.publish`, no como hijo: la relación es de causalidad diferida, no de llamada.
- **Relación con `correlationId`**: se **conserva**. Es el id de negocio, fijo, presente en los logs aunque no haya trazas y entre procesos que no instrumenten. Cuando haya trazas, el log suma `trace.id`/`span.id` (ECS los reconoce desde el MDC) y el `correlationId` pasa a ser un atributo del span raíz (`app.correlation_id`). No se sustituye uno por otro: el `traceId` caduca con el muestreo; el `correlationId` es durable en el outbox.
- **Muestreo**: 100 % en `local`/`staging`; en producción probabilístico (p. ej. 10 %) **más** conservar siempre las trazas con error o con duración > 3 s (muestreo por cola). Es una decisión para ese momento, con datos de volumen.

---

## 6. Alertas

Principio: **despierta a alguien lo que el usuario está sufriendo ahora y exige una acción humana inmediata; lo demás abre un ticket.** Hoy hay 11 reglas (etapa 18, `docs/ops/resilience-alerts.yml`); se conservan y se agregan 6. Un `page` sin acción clara es ruido.

### 6.1 Las 11 existentes (se conservan, sin cambios)

| Alerta | Severidad | Resumen |
| --- | --- | --- |
| `CircuitoAbierto` | page | `reservations_circuit_state == 2` por 2 min |
| `CatalogoRechazaLaIntegracion` | page | 4xx del catálogo (credencial o contrato roto) |
| `BaseDeDatosNoDisponible` | page | `persistence_unavailable` > 0 por 2 min |
| `OutboxAtrasado` | page | `messaging_oldest_seconds` > 300 por 2 min |
| `CircuitoOscilando`, `CatalogoSirviendoDatoViejo`, `ReintentosAgotados`, `PlazoDePeticionAgotado`, `MensajesMuertos`, `ConsumidorFallando`, `CicloDeMensajeriaFallando` | ticket | ver el archivo |

### 6.2 Las 6 nuevas (en `docs/ops/observability-alerts.yml`, archivo aparte de `resilience-alerts.yml`)

| Alerta | Métrica y umbral | Ventana | Severidad | Qué está roto para el usuario | Acción esperada |
| --- | --- | --- | --- | --- | --- |
| **`InstanciaCaida`** | `up{job="reservations"} == 0` | 2 min | **page** | Todo: nadie puede reservar | Revisar el proceso/contenedor; mirar `app.stopping` y el último `ERROR`; reiniciar y abrir incidente |
| **`ErroresEnEscrituras`** | `sum(rate(http_server_requests_seconds_count{method=~"POST|PUT|DELETE",status=~"5.."}[5m])) / sum(rate(http_server_requests_seconds_count{method=~"POST|PUT|DELETE"}[5m])) > 0.05` y tráfico ≥ 10 pet. | 5 min | **page** | Más de 1 de cada 20 altas/cambios/cancelaciones falla | Mirar `reservations_persistence_unavailable`, circuitos y `ERROR`; la causa casi siempre está en una de esas tres |
| **`ErrorInterno500`** | `increase(http_server_requests_seconds_count{status="500"}[10m]) > 0` | 10 min | ticket | Algunas peticiones fallan por un **defecto** (no por una dependencia) | Buscar `event=http.request` con `status=500` y el `error.type`; corregir. Sube a `ErroresEnEscrituras` si crece |
| **`LatenciaDelPostAlta`** | `histogram_quantile(0.95, …http_server_requests_seconds_bucket{method="POST",uri="/api/v1/reservas"}) > 3` | 10 min | ticket | Las altas están cerca de su plazo de 4 s; muchas vencerán | Mirar `reservations_request_stage` para ver qué tramo crece (catálogo, lecturas o escritura) |
| **`IdPNoDisponible`** | `increase(reservations_security_rejected_total{status="503"}[5m]) > 0` | 3 min | **page** | **Nadie puede autenticarse**, aunque el servicio funcione | Verificar el emisor/JWKS; recordar que se tolera una caída del JWKS de hasta 1 h con las claves en caché (`docs/17` H3): si ya se agotó, es una emergencia |
| **`AutenticacionAnomala`** | `sum(rate(reservations_security_rejected_total{status=~"401|429"}[5m])) > 5` (por segundo, sostenido) | 10 min | ticket | Posible abuso o un cliente mal configurado; el rate limit protege a los demás | Mirar `security.rejected` por `actorRef`; bloquear en el proxy si es un ataque |

Umbrales: **ninguno proviene de una medición real** (igual que los de `docs/18`); son puntos de partida defendibles. `ErroresEnEscrituras` (5 %) y `LatenciaDelPostAlta` (p95 > 3 s con plazo de 4 s) se deben recalibrar con una semana de tráfico. Una alerta sobre `reservations_events_recorded_total` cayendo a 0 en horario de operación (alta caída de actividad) queda **fuera por ahora**: depende de un patrón horario que no existe todavía.

**Qué NO alerta:** un solo circuito oscilando (ticket), el dato viejo (ticket), cualquier `WARN` aislado, la caída de Redis (degrada y no saca la instancia: coherente con `management.health.redis.enabled=false`).

---

## 7. Dónde se ven

### 7.1 Recolección

| Qué | Cómo se recolecta | Cambio |
| --- | --- | --- |
| **Métricas** | Prometheus recolecta `/actuator/prometheus` cada 15 s | Puerto de gestión **separado**: `management.server.port=${MANAGEMENT_PORT:9090}` con `management.server.address=127.0.0.1` en `local`. En producción, no se publica fuera de la red interna |
| **Logs** | La aplicación escribe JSON a **stdout** (producción: el orquestador los recoge) y, en `local`, también a `logs/reservations.json` (`logging.structured.format.file=ecs`) | Propiedades en `application.properties` / `application-local.properties` |

**Seguridad del puerto de gestión** (decisión que hay que verificar, §10): hoy `/actuator/**` exige `SCOPE_operations:read` en el mismo puerto, y Prometheus no tiene cómo conseguir un JWT. Se propone: con el puerto separado, una cadena de seguridad propia para ese contexto que permite `health` y `prometheus` **sin token** (el límite es la red: puerto no publicado) y **niega todo lo demás**; el puerto de la API conserva `operations:read` para `/actuator/**` por si se expone por error. **Riesgo explícito:** si el puerto 9090 se publicara, cualquiera leería métricas operativas (sin datos personales: las etiquetas están acotadas, §4.4). Es una decisión de red, no de aplicación.

### 7.2 `compose.yaml`: perfil `observability`

Todo opt-in (perfil), gratis y local; nada requiere cuenta. Como esta máquina tiene poca RAM libre, **dos sub-perfiles** para no pagar lo que no se usa:

| Servicio | Imagen (open source) | Perfil | Para qué | Puerto (solo `127.0.0.1`) |
| --- | --- | --- | --- | --- |
| `prometheus` | `prom/prometheus` | `observability` | Recolecta métricas y evalúa `docs/ops/resilience-alerts.yml` (montado como reglas) | 9091 |
| `grafana` | `grafana/grafana-oss` | `observability` | Dashboards + exploración; datasources provisionados (Prometheus, Loki) | 3000 |
| `loki` | `grafana/loki` | `observability-logs` | Almacena y consulta logs | 3100 |
| `alloy` | `grafana/alloy` | `observability-logs` | Lee `logs/*.json` del anfitrión y los envía a Loki | — |

- **Sin Alertmanager en local.** Las alertas se ven en la pantalla de alertas de Prometheus. Enrutar a una persona (correo, chat) es una decisión de producción que no se puede probar gratis con un destino real; hacerla pasar por probada sería mentir.
- **Prometheus recolecta** `host.docker.internal:9090/actuator/prometheus` (la aplicación corre en el anfitrión con `mvnw spring-boot:run`, como hoy; sólo las dependencias están en Docker). En Docker Desktop de Windows `host.docker.internal` resuelve; en Linux haría falta `extra_hosts`.
- **Dashboards provisionados** (un archivo JSON versionado en `ops/grafana/`): *API* (tasa y p95 por endpoint, errores 5xx, degradadas), *Dependencias* (estado de circuitos, llamadas al catálogo por `outcome`, Hikari), *Mensajería* (pending, lag, DLQ, entrega extremo a extremo).
- **Consulta de un caso** (el flujo de soporte): en Grafana → Explore → Loki → `{service_name="flight-reservations"} | json | correlationId="<id de X-Request-ID>"` devuelve la petición, el evento, la publicación y el consumo en orden.
- **Recursos:** estimación (no medida) de ~0,5–0,8 GB de RAM para `observability` y ~0,4 GB más para `observability-logs`. Por eso son perfiles aparte.

---

## 8. Volumen de logs

Estimación **no medida**; supuestos declarados.

Supuestos: línea JSON ECS ≈ 700 bytes; mezcla 80 % lecturas / 20 % escrituras; 10 peticiones/s sostenidas.

| Esquema | Líneas por petición | Líneas/s | Bytes/día |
| --- | --- | --- | --- |
| **Hoy**: 2 líneas de acceso por petición (+1 por rechazo) | 2,0 | 20 | ≈ 1,2 GB |
| **Ingenuo** (el ejemplo del requerimiento): `INFO` por consulta al catálogo | `POST`: 2 + 8 = 10; `GET`: 2 → media 3,6 | 36 | ≈ 2,2 GB |
| **Propuesto**: línea de acceso **solo** para escrituras, errores (≥ 400) y lentas (> 1 s); una línea por evento de dominio; el catálogo resumido en campos | lecturas rápidas: 0; escrituras: 1 acceso + 1 evento = 2; errores y lentas: ≈ 1 | ≈ 0,2 × 2 + 0,03 ≈ **0,43** | ≈ **4,3 líneas/s ≈ 260 MB/día** |

Con 100 peticiones/s el esquema propuesto sube a ≈ 2,6 GB/día; el ingenuo a ≈ 22 GB/día. Es aceptable porque el volumen crece con las **escrituras y los errores**, que son los hechos que alguien va a reconstruir, y no con el tráfico de lectura, que ya cubren las métricas. Si hiciera falta recortar más: muestrear los `INFO` de acceso de escrituras exitosas (conservando siempre los de error), que es una palanca por configuración.

---

## 9. Qué cambia en el código y en `compose.yaml`

### 9.1 Por paquete

| Paquete | Se conserva | Se reemplaza | Se agrega |
| --- | --- | --- | --- |
| `domain` | Todo. **No loguea ni mide** | — | Regla ArchUnit: `domain` no depende de `org.slf4j`, `ch.qos.logback` ni `io.micrometer` |
| `application` | `ReservationService`, `OutboxDispatcherService`, `NotificationConsumerService` | — | Logs de negocio por **SLF4J** (`reservation.created/modified/cancelled/replayed`, `messaging.dead`). Regla ArchUnit: sólo `org.slf4j.Logger` (y el puerto `LogContext` para el id por mensaje); **no** `org.slf4j.MDC`, `logback` ni `micrometer` |
| `infrastructure/security` | `RequestSafetyFilter` (su rol de primer filtro), la política de rechazo | Las **dos** líneas `INFO` por petición → una línea de acceso con la política de §3.2. `actorRef` pasa a HMAC | Poner/limpiar `correlationId` y `actorRef` en el **MDC**; acumular `catalog_calls`/`catalog_ms`; métrica `security.rejected`; línea `security.rejected` con razón y límite de frecuencia |
| `infrastructure/adapter/in/scheduling` | `MessagingScheduler` | — | `correlationId` por ciclo; `task.run`/`task.failed`; `reservations.scheduler.duration` |
| `infrastructure/adapter/in/rest` | `ReservationExceptionHandler` (ya registra tipos, no mensajes) | Los mensajes interpolados `"…; tipo=" + kind` → mensaje constante + `error.type` | — |
| `infrastructure/adapter/out/persistence` | Reserva + evento + auditoría en una transacción | `IntegrationEvent.correlationId = savedEvent.eventId()` → el `correlationId` de la petición (leído del MDC por el adaptador) | `reservations.events.recorded`; timer `request.stage{write}` |
| `infrastructure/adapter/out/airport` | La cadena de decoradores | — | Timer `reservations.catalog.calls{outcome}` en `BudgetedCityLookupClient`; log `dependency.call` sólo en fallo o `DEBUG` |
| `infrastructure/adapter/out/messaging` / `in/messaging` | Publicador y consumidor | — | Reponer el `correlationId` del mensaje en el MDC por mensaje; `messaging.published/dead/consumed`, `delivery.latency` |
| `infrastructure/resilience` | `ThrottledLog`, `DegradedResponses`, `ResilienceConfiguration` | Los mensajes con `{}` pasan a constante + campos (`circuit`, `from`, `to`) | — |
| `infrastructure/config` | Propiedades existentes | — | `management.*` (puerto, histogramas, etiquetas comunes); cadena de seguridad del puerto de gestión |
| `application/port/out` | Los puertos existentes | — | `LogContext` (un método; ver §1.4) |
| `infrastructure/logging` (nuevo) | — | — | `MdcLogContext` (implementa `LogContext` con el MDC); `StructuredLoggingJsonMembersCustomizer` de último recurso (JWT/email → `[REDACTED]`); utilidad `Correlation` (abrir/cerrar el MDC con try-with-resources) |
| `src/main/resources` | `application.properties` | — | `logging.structured.*`, `management.*`, histogramas; **ningún `logback-spring.xml`** (el soporte nativo lo evita) |
| `compose.yaml` y `ops/` | Postgres, Redis, RabbitMQ, `api-catalog` | — | Perfiles `observability` y `observability-logs` (§7.2); `ops/prometheus/prometheus.yml`, `ops/grafana/provisioning/**`, `ops/alloy/config.alloy` |
| `docs/ops` | `resilience-alerts.yml` | — | 6 reglas nuevas (§6.2) en el mismo archivo |
| `pom.xml` | Todo | — | **Ninguna dependencia nueva.** (Trazas: ninguna hasta que se cumpla §5.2) |

`ArchitectureTest` sigue en verde: no se añade ninguna dependencia nueva de `domain`/`application` hacia infraestructura. Las dos reglas nuevas **endurecen** lo que hoy sólo es costumbre (hoy ninguna capa interna loguea).

### 9.2 Orden de implementación

1. **Verificar los supuestos INFERIDOS** (§10) con un test de arranque que renderice una línea ECS y consulte `http.server.requests`. Es barato y decide si el resto del diseño se sostiene.
2. Formato JSON + propiedades de servicio + MDC con `correlationId` (peticiones y tareas). Prueba de que **todo** registro lo lleva.
3. Cablear el `correlationId` de la petición al `IntegrationEvent` y reponerlo al despachar/consumir. Prueba de extremo a extremo con RabbitMQ real: un `correlationId` en la petición aparece en el consumo.
4. Logs de negocio (`reservation.*`, `messaging.dead`) y línea de acceso única; prueba de valores canario (§3.3).
5. Métricas nuevas (§4.3) + prueba de cardinalidad.
6. Puerto de gestión separado + cadena de seguridad + perfil `observability`; alertas nuevas.
7. Perfil `observability-logs` (Loki + Alloy) y los tres dashboards.

### 9.3 Pruebas que acompañan al diseño

`StructuredLogShapeTest` (campos obligatorios y catálogo cerrado de `event`), `CorrelationEverywhereTest` (HTTP, tarea, despachador, consumidor), `SensitiveDataNeverLoggedTest` (canarios), `MetricCardinalityTest`, `ApplicationPropertiesTest` ampliado (puerto de gestión, histogramas, `bind=OFF`), `AlertRulesTest` ampliado, reglas ArchUnit de logging.

---

## 10. Lo que este diseño supone sin haberlo ejecutado

| Supuesto | Estado | Cómo se confirma |
| --- | --- | --- |
| El formateador ECS de Boot 3.5.16 vuelca los pares clave-valor de SLF4J como campos de primer nivel y el MDC como campos | **Inferido** (las propiedades existen, VERIFICADO; el comportamiento no se ejecutó) | Paso 1 de §9.2: un test que escribe una línea y la parsea |
| `http.server.requests` existe y su `uri` es la plantilla | **Inferido** de la autoconfiguración | Mismo test: consultar el `MeterRegistry` tras una petición |
| Las peticiones rechazadas por Spring Security antes de MVC (401/403) llevan `uri=UNKNOWN` y no una ruta cruda | **Inferido** | Mismo test |
| Una cadena de seguridad propia para el puerto de gestión separado se aplica en el contexto hijo de Actuator | **Inferido**; en Spring Boot el contexto de gestión es un contexto hijo con sus propios filtros | Prueba de integración que pida `/actuator/prometheus` en el puerto 9090 sin token, y `/actuator/env` (debe fallar), y el mismo `/actuator/prometheus` en el puerto de la API (debe exigir el scope) |
| `prom/prometheus` alcanza `host.docker.internal:9090` desde Docker Desktop en Windows | **Inferido** | Levantar el perfil y mirar *Status → Targets* |
| El presupuesto de logs (§8) | **Estimado** con supuestos declarados | Medir bytes por línea y líneas por petición con tráfico real de la demo |
| Los umbrales de §6.2 | **Sin medición** | Una semana de tráfico; hasta entonces son puntos de partida |
| Dos instancias a la vez con `correlationId` por ciclo de tarea | No probado | Con dos instancias, buscar que no haya colisión (los UUID no colisionan; lo que se prueba es que cada ciclo tenga el suyo) |

## 11. Qué queda fuera, a propósito

- **Trazas distribuidas** (§5): decididas como "todavía no", con los disparadores explícitos.
- **Alertmanager y enrutamiento a personas** (§7.2): depende de un canal real.
- **Retención y rotación de logs en producción**: la define el orquestador/plataforma de logs; aquí sólo se fija el formato y el volumen.
- **SLOs formales con presupuesto de error**: hace falta tráfico real para fijarlos; §6 usa umbrales simples.
- **Confirmación de reserva**: no existe como operación (§0).

---

## 12. Implementación — lo que cambió respecto al diseño y lo que se verificó

Implementado el 2026-11-07 en el orden de §9.2. La suite completa (`docs/18` §6.1) terminó en **BUILD SUCCESS: 359 pruebas unitarias/de arquitectura y 65 de integración, sin fallos**.

### 12.1 Supuestos de §10: resultado

| Supuesto | Resultado | Cómo se comprobó |
| --- | --- | --- |
| El formateador ECS vuelca MDC y pares clave-valor como campos de primer nivel | **Confirmado, con una corrección:** los nombres con punto salen **anidados** | `ObservabilityIT` parsea la salida real de consola |
| `http.server.requests` existe y su `uri` es la plantilla | **Confirmado.** Valores medidos: `/api/v1/reservas` y `/api/v1/reservas/{reservaId}`; un id crudo (`987654`) nunca aparece. Con `@SpringBootTest` hace falta `@AutoConfigureObservability` para que se exporte | `ObservabilityIT` |
| Una cadena de seguridad propia aplica en el puerto de gestión separado | **Confirmado.** Con el puerto separado `/actuator/prometheus` responde 200 sin token, `/actuator/metrics` 403, y en el puerto de la API `/actuator/prometheus` sigue pidiendo identidad (401) | `ObservabilityIT` y la aplicación real en ejecución |
| `prom/prometheus` alcanza `host.docker.internal:9090` desde Docker Desktop (Windows) | **Confirmado**, incluso con la aplicación escuchando sólo en `127.0.0.1`: el objetivo quedó `up` y las 17 reglas (11 + 6) cargaron sanas | Se levantó el perfil con la aplicación corriendo |
| Grafana provisionado y Loki/Alloy | **Confirmado:** datasources `Prometheus` (con `health: OK`) y `Loki`, el tablero cargado, y una consulta LogQL `| json | event="security.rejected"` devolvió registros reales de la aplicación con el nivel como etiqueta | Se levantaron `observability` y `observability-logs` con la aplicación real y se hicieron peticiones |
| Presupuesto de logs (§8) | **Corregido** (§12.3) | Cuenta de líneas por operación |
| Umbrales de §6.2 | **Sin medición**, igual que antes | — |
| Dos instancias a la vez | **No probado** | — |

### 12.2 Defectos que la ejecución real encontró (y que el diseño no veía)

1. **Un SLO inválido hacía fallar TODOS los `POST`.** `DistributionSummary.serviceLevelObjectives(0, …)` lanza `InvalidConfigurationException` (los cubos deben ser > 0). Se producía en el `finally` del filtro de acceso: la respuesta ya estaba calculada y el cliente recibía una conexión cortada. Corregido, y además **el registro de acceso y las métricas ya no pueden romper una petición** (`try/catch` con aviso limitado).
2. **`actorRef` o `correlationId` repetidos como par clave-valor pierden el registro entero.** Si el MDC y los pares clave-valor traen el mismo nombre, el formateador ECS lanza `Duplicate nested pairs added under 'actorRef'` y Logback descarta la línea sin más ruido que un mensaje de estado. En la primera ejecución real **desaparecieron todas las líneas de acceso y de rechazo**. Regla: esos dos campos viajan **sólo por el MDC**, nunca como `addKeyValue`; `StructuredLogShapeTest` lo hace cumplir sobre el código fuente.
3. **El Throwable no se adjunta al log.** Adjuntarlo escribiría `error.message` (puede traer SQL o URLs). El `500` escribe `errorClass`, `rootCause` y las 6 primeras líneas de la traza (`frames`) sin el mensaje (`StackFrames`).
4. **El `service.version` no se filtraba** (`@project.version@` salía literal porque el `pom.xml` no filtra recursos): ahora es `${SERVICE_VERSION:dev}`, que inyecta el despliegue.

### 12.3 Desviaciones del diseño

| Diseño | Implementado | Por qué |
| --- | --- | --- |
| `reservations.security.rejected{status, stage}` | `{status}` solamente | El estado no distingue de forma fiable entre filtro externo, interno y puntos de entrada; la razón queda en el log (`reason`) |
| `reservations.catalog.calls{outcome}` con `timeout` | `{outcome}` ∈ {`ok`, `not_found`, `client_error`, `upstream_error`, `transport`, `invalid_response`, `deadline`, `saturated`, `circuit_open`} | La capa que mide está bajo el circuito y el bulkhead; `transport` agrupa timeout y fallo de conexión (el circuito ya los cuenta aparte) |
| `reservations.idempotency.replays` | `reservations.idempotency.hits` | Se cuenta una clave ya usada; que sea repetición o conflicto lo decide el servicio, que no mide |
| `reservations.messaging.consumed{type, outcome ∈ processed, duplicate, rejected}` | `{type, outcome ∈ accepted, quarantined}` | El inbox no devuelve si un mensaje era duplicado; el almacén decide dentro |
| `task.run` por ciclo | No se emite; sólo `task.failed` y el timer `reservations.scheduler.duration{task}` | Un ciclo sin trabajo es ruido (§3.2) y `dispatch(50)` no devuelve cuántos procesó |
| Purga diaria y su tarea `purge` | No existe en este repositorio | — |
| Alertas nuevas en `resilience-alerts.yml` | En `docs/ops/observability-alerts.yml` (archivo aparte) | La regla de `AlertRulesTest` de la etapa 18 exige métricas `reservations_`; las nuevas usan también `up` y `http_server_requests_*` |
| Eventos de §1.5 | Se añadieron `messaging.deliver`, `messaging.rejected` y `error.unexpected` | Hacían falta para entrega al trabajador, mensaje inválido y el 500 |
| `messaging.publish` / `messaging.deliver` a `INFO` | A `DEBUG` si fueron bien; `WARN`/`ERROR` si fallan | La cadena petición → evento → consumo queda cubierta por `http.request`, `reservation.*` y `messaging.consume` (todas `INFO`) |
| Etiqueta del circuito `name` (inventario §4.1) | `dependency` (corregido en el inventario) | Error de transcripción del diseño |

**Volumen corregido (§8).** El esquema implementado emite **3 líneas `INFO` por escritura** (acceso + `reservation.*` + `messaging.consume`), no 2. Con los mismos supuestos (700 B/línea; 80 % lecturas; 10 peticiones/s): 0,2 × 3 + 0,03 ≈ **0,63 líneas **por petición** = 6,3 líneas/s a 10 peticiones/s ≈ 13 MB/hora ≈ 0,32 GB/día (corregido en la etapa 21: antes se leyó como líneas por segundo)** frente a ≈ 2,2 GB/día del esquema ingenuo. Sigue siendo una estimación **no medida**.

### 12.4 Qué se agregó, por paquete

| Paquete | Nuevo / modificado |
| --- | --- |
| `application/port/out` | `LogContext` (puerto de un método para declarar la correlación) |
| `application/messaging`, `application/service` | Logs de negocio por SLF4J (`reservation.*`, `messaging.*`); el despachador, el consumidor y el trabajador reponen la correlación del mensaje por `LogContext`; `DispatchStore.Claim` y `NotificationInbox.Work` llevan `correlationId`, `type` y (el trabajador) `occurredAt` |
| `infrastructure/logging` | `Correlation`, `MdcLogContext`, `RedactingJsonCustomizer`, `StackFrames`, `LifecycleLogger` |
| `infrastructure/observability` | `ObservedDispatchStore`, `ObservedNotificationInbox`, `ObservedReservationStore`, `ObservedBookingCatalog` (decoradores de los puertos que miden sin que `application` conozca Micrometer) |
| `infrastructure/security` | `RequestSafetyFilter` (MDC, **una** línea de acceso, tramos, cuerpo antes del permiso), `SecurityProblems` (`security.rejected` + métrica), `ActorRefs` (HMAC), `ManagementSecurityConfiguration` |
| `infrastructure/adapter/in/scheduling` | `MessagingScheduler`: una correlación por ciclo y `scheduler.duration` |
| `infrastructure/adapter/out/persistence` | El evento del outbox lleva la correlación de la petición (antes el id del evento); `MessageFields` |
| `infrastructure/adapter/out/airport` | `BudgetedCityLookupClient`: timer `catalog.calls` y cargo al tramo `catalog` |
| `infrastructure/resilience` | `ThrottledLog.log(...)` estructurado y acotado; `RequestBudget` acumula tramos |
| Raíz del repositorio | `ops/` (Prometheus, Grafana, Alloy), perfiles de `compose.yaml`, `docs/ops/observability-alerts.yml`, `.gitignore` (`logs/`) |

### 12.5 Cómo usarlo en local

```bash
# 1) PostgreSQL y la aplicación (como siempre; el perfil local escribe también logs/reservations.json)
./mvnw spring-boot:run -Dspring-boot.run.profiles=local

# 2) Métricas y tableros: Prometheus en :9091, Grafana en :3000 (admin / GRAFANA_PASSWORD, por omisión grafana_local_only)
docker compose --profile observability up -d

# 3) Además, logs en Grafana → Explore → Loki
docker compose --profile observability --profile observability-logs up -d
```

Consulta de un caso en Loki: `{service_name="flight-reservations"} | json | correlationId="<valor de X-Request-ID>"`.

### 12.6 Límites que quedan

- **Umbrales sin medición real**, y las alertas no se enrutan a nadie (no hay Alertmanager en local, a propósito).
- **`actorRef` sin clave configurada** cambia entre reinicios e instancias (`reservations.security.actor-ref-key`); la aplicación lo avisa al arrancar.
- **El puerto de gestión no tiene autenticación**: su límite es la red. Escucha en `127.0.0.1` por omisión; un despliegue en contenedor pone `MANAGEMENT_ADDRESS=0.0.0.0` y **no debe publicar** ese puerto.
- **Los registros de librerías** (Tomcat, Hibernate, Flyway) fuera de un trabajo no llevan `correlationId`; los propios sí, incluidos arranque (`startup`) y apagado (`shutdown`).
- **Las sondas de salud cambian de puerto.** `/actuator/health` (y `/liveness`, `/readiness`) ya **no se sirven en el puerto de la API**: responden 404 allí y 200 en el de gestión. Cualquier sonda de un orquestador debe apuntar al puerto `9090`. Se descubrió porque una prueba de integración de la etapa 18 daba por hecho lo contrario.
- **Trazas:** siguen sin implementarse (§5); las observaciones de tramo ya son métricas y serían spans con sólo agregar el puente.
- **Dashboards y consultas** se comprobaron contra datos reales sólo en los paneles que la ejecución de prueba alimentó (API, seguridad, tramos); los de catálogo y mensajería se validaron estructuralmente y por el nombre de las métricas en la salida de Prometheus que la aplicación publica en ese contexto (sin broker ni catálogo remoto).

### 12.7 Enmiendas por la auditoría de la etapa 20 (`docs/20-auditoria-observabilidad.md` §9)

Lo que cambió respecto a lo descrito arriba; manda sobre las secciones anteriores donde difieran.

- **§1.5 (catálogo de `event`):** se añade `request.deadline`. `messaging.consume` lo escribe `JdbcNotificationInbox` (con `outcome`), no `application`.
- **§1.3 (`http.request`):** gana `outcome` (`success`/`client_error`/`server_error`/`redirect`) y `error.code` (el `codigo` del problema).
- **§2 (niveles):** lo que dispara una alerta `page` se registra `ERROR`; una dependencia que degrada y se recupera, `WARN` **con límite de frecuencia y cuántos se suprimieron**.
- **§3.3 (datos sensibles):** la red de redacción es ahora por **valor conocido** (secretos del entorno) y por **forma** (JWT, `Bearer`, `nombre=valor`, cabeceras de autenticación, email), lineal y con cota de 8 192 caracteres.
- **§4 (métricas):** etiquetas por categoría cerrada en lugar de la clase de la excepción; nuevas `reservations.errors{codigo}`, `reservations.responses.degraded{source}`, `reservations.messaging.quarantined{reason}`, `reservations.security.jwks.*` y `reservations.health.up`; `http.server.requests` gana `error_code`.
- **§6 (alertas):** 12 en `observability-alerts.yml`; las que miran contadores perezosos usan la forma que ve la primera aparición (`docs/20` O-05).
- **§8 (volumen):** el tamaño medido de una línea es de **569–619 bytes** (no 700). El resto del cálculo no cambia: ≈ 3 líneas `INFO` por escritura y 0 líneas por hora de relevo en régimen normal.
- **Sondas de salud** en el puerto de gestión (`9090`); el pool del planificador es de 5 hilos.
