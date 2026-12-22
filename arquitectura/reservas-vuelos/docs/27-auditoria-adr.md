# 27 — Auditoría de consistencia de los ADR

Etapa: revisión. Fecha: 2026-11-09. Entrada: los 22 ADR de [`docs/adr/`](adr/README.md) (los 3 que ya existían —0010, 0012, 0015— y los 19 redactados en la etapa 26) contrastados con el código, `application.properties`, `docs/api/openapi.yaml`, los workflows y los documentos de diseño.
Las secciones 1 a 7 **identifican y ordenan** (no corrigen); la remediación posterior está en la sección 8.

> **Una advertencia sobre quién audita a quién.** Los 19 ADR nuevos los escribí yo en el paso anterior, y esta auditoría encontró errores en ellos (H3, H4, H5, H6, H7, H8). También invalida dos afirmaciones del propio `docs/adr/README.md` («0015 sin cambio de estado» y «no hay contradicciones», H1 y H16). Los hallazgos se listan igual que los de los ADR anteriores. Esta auditoría también corrigió dos referencias a líneas de `application.properties` que ella misma había citado mal antes de entregarse: por eso las citas de propiedades van por **nombre**, no por número de línea (H15).

## 0. Diferencias entre el requerimiento y el repositorio real

| El requerimiento dice | Repositorio real | Efecto |
| --- | --- | --- |
| ADR existentes 0003, 0004 y 0005 | Existen **0010, 0012 y 0015** (número = etapa de origen) | Se audita lo que hay |
| `HexagonalArchitectureTest`, `OpenApiContractTest` | `ArchitectureTest`; el contrato lo custodia `PostgresPersistenceIT.runtimeOpenApiMatchesVersionedContractAndSwaggerIsAvailable` | Los ADR citan los nombres reales |
| `application.yml` | `application.properties` | Los valores se buscan allí |
| `docs/security/threat-model.md`, `docs/performance/cache-bottlenecks.md`, `docs/messaging/*.md`, `docs/etapas/` | **No existen**. Los documentos de diseño son `docs/05` … `docs/25` | El contraste se hizo contra esos y contra el código; **no se pudo contrastar contra las etapas** (H16) |

## 1. Tabla de hallazgos

Severidad: **Máxima** = el ADR dice algo que el código contradice **y** creerle lleva a una decisión equivocada; **Alta** = discrepancia con el código o contradicción entre ADR de efecto moderado; **Media** = el ADR no se puede revisar o verificar bien; **Baja** = envejece o confunde. Todas las discrepancias con el código se comprobaron leyendo el archivo; lo que es razonamiento y no se reprodujo se marca *[razonado]*.

| # | Hallazgo | Categoría | ADR y sección | Evidencia contraria | Impacto | Sev. |
| --- | --- | --- | --- | --- | --- | --- |
| **H1** | El ADR afirma que el `correlationId` del evento **no** es el id de la petición HTTP; hoy lo es | Contradicción **y** discrepancia con el código | **0015**, «Idempotencia, orden y privacidad», 3.er párrafo: «CorrelationId usa el UUID persistido del evento… no se afirma que sea el X-Request-ID histórico HTTP» (línea 41) | `ReservationPersistenceAdapter.java:95`: `Correlation.currentUuid().orElse(savedEvent.eventId())` toma el id de la petición y solo cae al del evento si no hay petición. `ObservabilityIT.aRequestWithAKnownIdLeavesThatSameValueInEveryRecordAndInTheOutboxEvent` (línea 347). **0018** lo establece («el id viaja al evento») sin declarar que reemplaza a 0015, y `docs/adr/README.md` dice que 0015 no cambia de estado | Quien diseñe un consumidor o una búsqueda de incidentes creyendo a 0015 montará otro esquema de correlación para algo que ya existe | **Máxima** |
| **H2** | La referencia de actor en los logs no es un SHA-256: es un HMAC con clave de configuración; y la lista de exigencias de `prod` está desactualizada | Discrepancia con el código | **0012**, «Datos sensibles y auditoría» (línea 50: «referencia SHA-256 de la identidad/IP») y «Protección en reposo y perfiles» (línea 58: exigencias de `prod`) | `ActorRefs.java` (javadoc): «Antes era un SHA-256 sin sal… Ahora es un HMAC-SHA-256 con una clave de configuración (`reservations.security.actor-ref-key`); sin clave se genera una al azar por proceso». `ProductionSecurityGuard.java`: exige además `ENVIRONMENT` ≠ `local`, `SERVICE_VERSION`, la clave de al menos 32 caracteres y `MANAGEMENT_ADDRESS`, que 0012 no menciona. Ningún ADR documenta el cambio | El ADR sugiere una referencia **estable** entre instancias y reinicios y una exigencia de `prod` incompleta; sin clave la referencia cambia en cada proceso (aviso `actor-ref-key no está configurada`) | **Máxima** |
| **H3** | El ADR dice que el contrato no documenta `Retry-After` ni `X-Degraded`; ya los documenta | Discrepancia con el código | **0006**, «Consecuencias → Empeora», 3.er punto | `grep -c "Retry-After\|X-Degraded" docs/api/openapi.yaml` → **5** coincidencias (versión del contrato 1.4.0) | Un consumidor creería que debe manejar esas cabeceras sin contrato, o que el equipo tiene una deuda ya pagada | **Alta** |
| **H4** | El ADR atribuye a las 23 alertas una expresión que detecta una serie recién creada; solo 9 la usan | Discrepancia con el código | **0021**, «Decisión» | Recuento sobre `docs/ops/*.yml`: 23 alertas, **9** con `unless … offset` (`CatalogoSirviendoDatoViejo`, `CatalogoRechazaLaIntegracion`, `BaseDeDatosNoDisponible`, `ConsumidorFallando`, `CicloDeMensajeriaFallando`, `ErrorInterno500`, `IdPNoDisponible`, `MensajeEnCuarentena`, `MensajeVenenoso`). Las otras 14 no usan ese patrón (por ejemplo `InstanciaCaida` es `up{job="reservations"} == 0`) | Sobreestima la protección contra el caso «contador que nace en 1»: 14 alertas no lo cubren | **Alta** |
| **H5** | «Los reintentos existen solo para el GET del catálogo» y «la regla ArchUnit impide por construcción que se reintente una escritura»: la primera choca con 0015 y la segunda promete más de lo que comprueba la regla | Contradicción **y** discrepancia con el código | **0016**, «Decisión» y «Consecuencias → Mejora» (2.º punto) frente a **0015**, «Reintentos y DLQ» | `RetryPolicy.java` y `OutboxDispatcherService.java:36` (`>=5`): hasta 5 intentos de publicación con backoff de 30 s y jitter ±20 %. `ArchitectureTest.retries_exist_only_for_the_idempotent_catalog_get` solo prohíbe **importar** `io.github.resilience4j.retry` fuera de ciertos paquetes; no impide un bucle propio ni la política de 0015 | Un lector concluye que no hay reintentos fuera del catálogo, o que la regla garantiza el comportamiento. Son dos mecanismos distintos (HTTP en proceso frente a entrega durable por la base) y 0016 no lo dice | **Alta** |
| **H6** | «`/actuator/**` conserva `operations:read` en el puerto de la API»: salud, liveness y readiness son anónimas en esa cadena | Discrepancia con el código | **0020**, «Decisión» | `SecurityConfiguration.java:78`: `GET /actuator/health`, `/liveness`, `/readiness` → `permitAll()`; el resto de `/actuator/**` sí exige `SCOPE_operations:read` (línea 79). Hoy esas rutas no se sirven en el puerto de la API (404 medido), así que el efecto es latente | Si alguien vuelve a unir los puertos, la salud queda pública y 0020 no lo avisa | **Media** |
| **H7** | «Una reserva creada durante el recorrido no duplica ni salta filas ya servidas» no está garantizado | Consecuencia vaga / afirmación excesiva *[razonado]* | **0007**, «Consecuencias → Mejora» | `ReservationQueryPersistenceAdapter.java:26`: `cb.greaterThan(root.get("id"), afterId)` con orden por `id`. Un `IDENTITY` reserva el id antes del commit: una fila con id menor puede confirmarse después de que el cursor pasó y **no aparecer**. No se reprodujo | Un consumidor que concilie reservas por listado podría perder filas sin saberlo | **Media** |
| **H8** | El contexto afirma una restricción que ningún documento registra | Contexto contaminado / decisión inventada | **0018**, «Contexto»: «El proyecto no admite dependencias de logging adicionales sin motivo» | `docs/19` §1.1 solo dice «una dependencia más que mantener para algo que el framework ya hace»: es un argumento, no una restricción del proyecto | Presenta una preferencia como regla y empuja a rechazar una alternativa por una norma que no existe | **Media** |
| **H9** | Se describe el comportamiento del CI como hecho, y los workflows **nunca se ejecutaron** | Discrepancia con el código (estado de verificación) | **0005** («cada corrida baja ≈ 1,3 GB»), **0001** («corre en los trabajos `unit` y `test`»), **0025** («abre o comenta un issue… se cierra solo») | `docs/24` §10 y `docs/25` cabecera: sin ejecución en GitHub. Solo 0024 lo declara en su *Estado*; los otros tres lo afirman en presente y 0005 cita una cifra de **tamaños de imagen locales** como si fuera medida del CI | Se cree que el pipeline ya demostró lo que solo está escrito | **Media** |
| **H10** | Los tres ADR anteriores no siguen el formato: contexto y decisión mezclados, sin «Consecuencias» ni «Alternativas descartadas», sin metadatos de origen y relaciones | Contexto contaminado / alternativa no registrada / consecuencia negativa ausente | **0010** («Contexto y decisión»), **0012** (no tiene contexto), **0015** («Contexto real» cuenta decisiones) | Encabezados reales de los tres archivos; solo tienen `Fecha` y `Estado`. Los riesgos están, pero dispersos en prosa («Quedan pendientes…», «Este riesgo no está cerrado») | No se pueden revisar ni citar como los demás; `AdrFilesTest` los exceptúa | **Media** |
| **H11** | ADR que contienen varias decisiones independientes | Convención («un ADR, una decisión») *[juicio, no contraste]* | **0012** (≥ 6: recurso protegido por JWT, propiedad, permisos de pasajeros, auditoría, TLS y perfiles, límites de recursos), **0015** (≥ 5: transporte, reintentos y DLQ, inbox e idempotencia, recuperación, retención) y, con menos claridad, 0016, 0018, 0022 y 0024 | Secciones de los propios archivos. La prueba de la palabra «además» (`grep -ci "además"`) marca 0012 (5) y 0010 (2) pero **no** marca 0016, 0018 ni 0024: no es fiable | Una decisión que cambia obliga a un reemplazo de todo el documento; ya pasó con 0012 (parcialmente reemplazado tres veces) | **Media** |
| **H12** | Decisiones significativas sin ADR | Decisión sin ADR | — (ver §4) | `application.properties:10-18, 30-42, 60, 64`, `ActorRefs.java`, `compose.yaml` (9 puertos solo en `127.0.0.1`) | Se vuelven a discutir desde cero o se cambian sin saber que eran elecciones | **Media** |
| **H13** | 10 alternativas descartadas quedan como «no se evaluó formalmente» o «no se registró» | Alternativa no registrada | **0001**, **0003**, **0004**, **0005**, **0006**, **0007**, **0013**, **0020**, **0023** | `docs/adr/alternativas-descartadas.md` (filas con esas frases). Es honesto, pero la decisión no se puede revisar con esa fila | Alguien reabrirá la alternativa sin saber si ya se probó | **Media** |
| **H14** | Consecuencias poco verificables o con un argumento sin comprobar | Consecuencia vaga | **0005** («dependen de la memoria disponible»; el argumento de `FOR UPDATE SKIP LOCKED` frente a H2 no se comprobó), **0007** («costo por página acotado», sin medición), **0013** («se añaden colas sin tocar el código», sin prueba), **0019** («ni dependencias ni infraestructura nuevas»: trivial), **0022** («un redeploy cambia solo ≈ 373 kB»: medido antes de subir dependencias, no repetido) | Lectura de cada sección frente a la prueba o archivo que debería respaldarla | Consecuencias que no se pueden comprobar | **Baja** |
| **H15** | Cifras y números de línea que envejecen | Discrepancia con el código (desfase) | **0016** («Consecuencias → Empeora»: «líneas 99-101»), **0001** («hoy son 378»), **0005** («375… 3 min 58 s») | `application.properties`: el comentario «NINGUNO viene de una medición real» está hoy en las líneas **102-104** (se insertaron 3 líneas con las sondas de salud). La suite unitaria tiene **383** pruebas | Referencias que apuntan a otra línea o a un número viejo | **Baja** |
| **H16** | Convenciones del propio README de ADR rotas o ambiguas | Convención | `docs/adr/README.md`: «Convenciones», «Relaciones» | (a) La convención pide enlazar la etapa de origen; `docs/etapas/` **no existe** y los ADR solo citan números. (b) La regla de numeración dice que se reutiliza el número de la etapa «cuando está libre», pero desde 0018 los números **no** coinciden con las etapas (0018 es la etapa 19; 0020 el 19-21). (c) Vocabulario de estado mixto: «Aceptada», «Implementado», «implementado con dependencias de despliegue pendientes». (d) «Sin cambio de estado: 0015» y «no se encontraron contradicciones» son **falsos** (H1) | El índice transmite una verificación que no ocurrió | **Media** |

### Detección: cómo se encontró cada hallazgo y cómo repetirlo

| # | Comando o prueba | Resultado si está bien | Resultado medido |
| --- | --- | --- | --- |
| H1 | `grep -n "correlation" src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ReservationPersistenceAdapter.java` y leer 0015 línea 41 | El ADR y el código dicen lo mismo | Código: usa el id de la petición; ADR: dice que no |
| H2 | `sed -n 1,15p …/security/ActorRefs.java` y `grep -n "SHA-256" docs/adr/0012*.md` | Un solo mecanismo descrito | ADR: SHA-256; código: HMAC con clave |
| H3 | `grep -c "Retry-After\|X-Degraded" docs/api/openapi.yaml` | 0 si el ADR tiene razón | **5** |
| H4 | Contar los bloques `- alert:` cuyo `expr` contiene `unless` en `docs/ops/*.yml` | 23 de 23 | **9 de 23** |
| H5 | `grep -rn ">=5" src/main/java/…/application/messaging/` y leer la regla `retries_exist_only_for_the_idempotent_catalog_get` | La regla coincide con la frase del ADR | La regla solo restringe una librería; hay reintentos propios |
| H6 | `sed -n 70,80p …/SecurityConfiguration.java` | `/actuator/**` siempre con scope | Tres rutas de salud en `permitAll` |
| H7 | Leer `findAfter` y razonar sobre `IDENTITY` | Orden y visibilidad coinciden | Puede saltar filas *[razonado]* |
| H8 | `grep -n "dependencia" docs/19-observabilidad.md` (§1.1) | La restricción está registrada | Solo un argumento |
| H9 | Releer `docs/24` §10 y los *Estado* de 0001, 0005, 0024, 0025 | Todos declaran «sin ejecutar» | Solo 0024 |
| H10 | `grep -c "^## Consecuencias" docs/adr/00{10,12,15}*.md` | 1 en cada uno | **0** |
| H11 | Contar los temas de la sección «Decisión» (juicio) | 1 | ≥ 5 en 0012 y 0015 |
| H13 | `grep -ci "no se evaluó\|no se registró\|no evaluado" docs/adr/alternativas-descartadas.md` | 0 | **10** |
| H15 | `grep -n "NINGUNO viene" src/main/resources/application.properties` | Línea citada por 0016 | 104, no 99-101 |
| H16 | `ls docs/etapas` | Existe | No existe |

## 2. Matriz de consistencia entre ADR

| Tema transversal | Qué dice cada ADR | ¿Coinciden? | Cuál manda |
| --- | --- | --- | --- |
| **Reintentos** | 0008: sin reintentos (etapa 08). 0010: «no se modifican». 0012: «no se introducen reintentos» y «no se reintenta ninguna escritura». 0016: solo el GET idempotente del catálogo, 3 intentos. 0015: hasta 5 intentos de publicación y procesamiento con backoff. 0004: los clientes pueden reintentar el POST | **Parcial.** 0008, 0010 y 0012 quedan reemplazados por 0016 (los *Estado* lo dicen). **0016 y 0015 chocan en la letra** (H5) | 0016 para reintentos HTTP en proceso; 0015 para la entrega durable de mensajes |
| **Idempotencia** | 0004: clave por usuario con reproducción. 0012 (enmienda de la etapa 17): igual. 0015: `UNIQUE` en el inbox y huella semántica. 0013: duplicados posibles, mismo `messageId` | **Sí** | 0004 en HTTP; 0015 en mensajería |
| **Degradación ante dependencia caída** | 0010: un error de Redis es un *miss*; sin copia local (enmendado). 0016: copia local con circuito abierto y dato viejo del catálogo. 0008: 503 sin respaldo. 0017: 503 `PLAZO_AGOTADO`. 0013/0015: el broker caído acumula en la outbox | **Sí**, con una enmienda ya declarada en 0010 | 0016 |
| **Datos sensibles** | 0012: minimización y referencia de actor (H2). 0010: solo códigos públicos. 0015: la DLQ guarda un marcador y un hash, y correlación (H1). 0013: eventos mínimos. 0018: logs sin mensajes de excepción | **No** en H1 y H2 | 0018 para logs; 0012 para datos en base. Ambos necesitan corrección |
| **Qué se expone hacia afuera** | 0006: documentación con `operations:read`, apagada en `prod`. 0012: salud anónima y documentación abierta solo en `local`. 0020: gestión anónima en otro puerto. 0022: `EXPOSE 8080` solo. 0023: `prod` exige TLS | **Sí**, salvo el matiz latente de H6 | 0020 para Actuator; 0006 y 0012 para documentación |
| **Identificador de petición y correlación** | 0012: `requestId` generado por el servidor. 0018: se acepta el del cliente si es un UUID canónico. 0015: el del evento | **No** con 0015 (H1) | 0018 |
| **Interruptores apagados por defecto** | 0008 proveedor, 0010 Redis, 0015 mensajería, 0006 documentación en `prod`, 0021 observabilidad | **Sí** | Cada uno en su área |
| **Plazos y timeouts** | 0008: sin timeouts. 0010: Redis 250 ms. 0016/0017: plazo por petición, base 1 s | **Sí** | 0016 y 0017 |

## 3. Tabla de verificación contra el código

Las filas «✗» son los hallazgos; las «✓» son afirmaciones comprobadas que **sí** se cumplen.

| Afirmación del ADR | Dónde se comprueba | ¿Se cumple? | Qué dice el código en realidad |
| --- | --- | --- | --- |
| 0001: 13 reglas ArchUnit | `ArchitectureTest.java` (13 `@ArchTest`) | ✓ | — |
| 0002: `ddl-auto=validate`, ids `BIGINT IDENTITY`, `V2` falla antes de inventar una moneda | `application.properties:36`, `V1…sql:2`, `V2…sql:4` | ✓ | — |
| 0003: ETag cubre el DTO completo y la identidad | `ReservationControllerTest.etagCoversSharedDataAndResourceIdentityNotOnlyVersion` | ✓ | — |
| 0004: `UNIQUE(usuario_id, idempotency_key)` y `CLAVE_IDEMPOTENCIA_UTILIZADA` | `V3…sql:16`, `ReservationExceptionHandler.java:107` | ✓ | — |
| 0006: springdoc 2.8.17, contrato 1.4.0, comparación en la IT | `pom.xml`, `openapi.yaml:9`, `PostgresPersistenceIT:228` | ✓ | — |
| **0006: el contrato no documenta `Retry-After` ni `X-Degraded`** | `docs/api/openapi.yaml` | **✗ (H3)** | Lo documenta (5 coincidencias) |
| 0007: `REPEATABLE_READ`, límite 1..100, lote 32, pool 20 | `ReservationQueryPersistenceAdapter:18`, `ReservationQuery:6`, `application.properties:30,40` | ✓ | — |
| **0007: no duplica ni salta filas** | `ReservationQueryPersistenceAdapter:26` | **✗ (H7)** *[razonado]* | Orden por `id` con `IDENTITY` |
| 0008: HttpClient 5 sin reintentos ni redirecciones; semáforo de 8 | `AirportProviderConfiguration:36`, `BoundedRemoteAirportCatalog` | ✓ | — |
| 0010: TTL 5 min / 30 s, capacidad 1000 (máx. 10000), positivo ≤ 1 h | `AirportCacheProperties.java` | ✓ | — |
| 0012: 120/min por identidad, ×5 por IP, 64 simultáneas, 64 KiB, 10000 contadores, 9 pasajeros | `SecuritySettings.java`, `SecurityConfiguration:111`, `AuthorizedReservationService:24` | ✓ | — |
| **0012: referencia de actor SHA-256** | `ActorRefs.java` | **✗ (H2)** | HMAC-SHA-256 con clave |
| **0012: exigencias de `prod`** | `ProductionSecurityGuard.java` | **✗ (H2)**, incompleta | Añade `ENVIRONMENT`, `SERVICE_VERSION`, clave de actor ≥ 32, `MANAGEMENT_ADDRESS` |
| 0013: despachador cada 5000 ms, `FOR UPDATE SKIP LOCKED` | `application.properties`, `JdbcDispatchStore`, `JdbcNotificationInbox` | ✓ | — |
| 0015: 5 intentos, backoff 30 s ±20 % hasta 30 min, lote 50, lease 30 s, 10 MiB, 16 KiB, 30 días y 60 s, retención 90 y 7 días | `OutboxDispatcherService`, `RetryPolicy`, `RabbitEventPublisher:35`, `JsonEventCodec:12`, `JdbcNotificationInbox:29`, `messaging-retention.sql` | ✓ | — |
| **0015: correlación ≠ id de la petición** | `ReservationPersistenceAdapter:95` | **✗ (H1)** | Es el de la petición |
| 0016: reintento 3 × (0,1 s → 0,5 s, jitter 0,5), circuito 10/5/50 %/0,5 s/30 s, dato viejo 2 h | propiedades `reservations.resilience.catalog-retry.*`, `catalog-breaker.*` y `stale.ttl` (iguales a los valores por omisión del código, según `ApplicationPropertiesTest`) | ✓ | — |
| **0016: reintentos solo en el catálogo / la regla lo impide** | `ArchitectureTest`, `RetryPolicy` | **✗ (H5)** | La regla restringe una librería; hay reintentos propios |
| 0017: plazos 4/4,5/2/3 s, mínimo 300 ms, reserva 1,25 s, 503 `PLAZO_AGOTADO`, conexión 1 s | `application.properties`, `RequestBudget:18,20`, `ReservationExceptionHandler:83` | ✓ | — |
| 0018: tope de 8192 caracteres, 5 pruebas de forma, id del cliente solo UUID | `RedactingJsonCustomizer:35`, `StructuredLogShapeTest`, `RequestSafetyFilter:69-74` | ✓ | — |
| 0020: `management.server.port` 9090 y dirección `127.0.0.1`; guard exige `MANAGEMENT_ADDRESS` | propiedades `management.server.port` y `management.server.address`, `ProductionSecurityGuard` | ✓ | — |
| **0020: `/actuator/**` con `operations:read` en el puerto de la API** | `SecurityConfiguration:78-79` | **✗ (H6)** | La salud es anónima |
| 0021: 11 + 12 = 23 reglas; Prometheus v3.0.1, Grafana 11.4.0 | `docs/ops/*.yml`, `compose.yaml` | ✓ | — |
| **0021: las 23 reglas con la expresión robusta** | `docs/ops/*.yml` | **✗ (H4)** | 9 de 23 |
| 0022/0023/0024/0025: tamaños, tiempos, umbrales y SHA medidos | `docs/22`–`25` | ✓ (mediciones locales) | — |

## 4. Decisiones sin ADR en el código y la configuración

Cada fila es un valor o mecanismo **elegido a mano**, con dónde está y por qué merecería un ADR. Donde no hay decisión sino un valor que simplemente quedó, se dice.

| Decisión | Dónde | Por qué merecería ADR |
| --- | --- | --- |
| **Referencia de actor como HMAC con clave y clave aleatoria por proceso si falta** | `ActorRefs.java`; `SecurityConfiguration.java:61-66`; `ProductionSecurityGuard.java:27` | Cambia lo que 0012 afirma (H2), tiene un modo degradado (la referencia cambia en cada reinicio) y una exigencia en `prod`. Es la única con efecto directo sobre un ADR vigente |
| **Parseo JSON estricto y errores sin detalle** | `application.properties:15-18` (`fail-on-unknown-properties=true`, `allow-coercion-of-scalars=false`, `include-message=never`, `include-stacktrace=never`) | Cambia el contrato observable: un campo desconocido o un número como texto da 400; ningún error filtra un mensaje. Un cliente lo nota |
| **Presupuestos contra clientes lentos** | `server.tomcat.connection-timeout=3s`, `keep-alive-timeout=20s` (`:10-11`) y el límite de lectura total del cuerpo en `RequestSafetyFilter` (`:43,95`, 5 s) | Decisión de seguridad con consecuencia (corta clientes legítimos lentos) documentada solo como comentario de la propiedad |
| **Todos los puertos de Compose solo en loopback** | `compose.yaml` (9 puertos `127.0.0.1:…`) | Política de exposición del entorno local; 0015 y 0020 la mencionan en parte |
| **Acceso a datos sin sesión abierta y con límites de carga** | `open-in-view=false`, `fail_on_pagination_over_collection_fetch=true`, `default_batch_fetch_size=32` (`:37-42`) | Condicionan cómo se escribe cualquier consulta nueva (una carga perezosa fuera de la transacción falla) |
| **Pool de planificación de 5 hilos, una tarea por hilo** | `spring.task.scheduling.pool.size=5` (`:13`), `MessagingScheduler.TASKS` | Si se añade una tarea programada hay que subirlo o bloquea a las otras |
| **Buckets de latencia alineados con los plazos** | `management.metrics.distribution.slo.http.server.requests=50ms…5s` (`:60`) | Las alertas de latencia dependen de esos cortes; 0021 no los menciona |
| **Pool de conexiones y topes SQL de 1 s** | `hikari.maximum-pool-size=20`, `query.timeout=1000`, `query-timeout=PT1S` (`:30-35`) | Medido en la auditoría H10; 0017 lo cita, pero el criterio «fallar rápido antes que encolar» no tiene ADR propio |
| **Salud sin detalles** | `management.endpoint.health.show-details=never` (`:64`) | Parte de 0020 en la práctica; no hay una frase que lo diga |

*Sin decisión detrás (quedó así):* los valores de `application.properties` que 0016 declara «iniciales, no medidos» y las capacidades por omisión de las cachés: se listan en sus ADR como deuda, no como decisión.

## 5. Mitigación propuesta por hallazgo (respetando la inmutabilidad)

Regla aplicada: **los tres ADR anteriores no se reescriben**; se corrige su *Estado* y se enlaza el ADR que los reemplaza. Los 19 ADR de la etapa 26 **se redactaron el 2026-11-09 y no se publicaron fuera del árbol de trabajo**; el repositorio no tiene git, así que no hay historial que conserve el texto previo. Por eso, **en esos 19 se justifica corregir en el lugar**, dejando al final una nota fechada «Corrección (etapa 27)» que diga qué decía antes.

| # | Mitigación |
| --- | --- |
| H1 | **Estado de 0015** → «parcialmente reemplazado por 0018 (la correlación del evento)» con enlace; 0018 añade que reemplaza a 0015 en ese punto; corregir el índice y las relaciones de `docs/adr/README.md` |
| H2 | **Nuevo ADR** (referencia de actor con HMAC y clave) que reemplaza en parte a 0012; **Estado de 0012** enlazado. No reescribir 0012 |
| H3 | Corrección en el lugar de 0006 (el contrato ya documenta las cabeceras), con nota fechada |
| H4 | Corrección en el lugar de 0021 (9 de 23 reglas usan el patrón; las demás son de otro tipo) |
| H5 | Corrección en el lugar de 0016: precisar «reintentos HTTP **en proceso**» y mencionar 0015; decir que la regla ArchUnit restringe una librería, no un comportamiento |
| H6 | Corrección en el lugar de 0020 (salud anónima en esa cadena) |
| H7 | Corrección en el lugar de 0007: sustituir la frase por la garantía real y anotar el riesgo de filas con id menor confirmadas tarde |
| H8 | Corrección en el lugar de 0018: dejar «se prefirió evitar una dependencia más» en lugar de una restricción |
| H9 | Corrección en el lugar de 0001, 0005 y 0025: distinguir «configurado» de «ejecutado»; quitar la cifra de 1,3 GB como medida del CI o marcarla *estimada* |
| H10 | **No reescribir 0010, 0012 ni 0015**. Dejar constancia en el índice de que anteceden al formato; los temas nuevos van en ADR nuevos |
| H11 | No dividir los ADR existentes; usar ADR nuevos para cada decisión que cambie (como H2). Para los de la etapa 26, aceptar el agrupamiento actual y anotarlo si crece |
| H12 | Escribir ADR nuevos **solo** para la referencia de actor (H2) y el parseo estricto de JSON; el resto, un párrafo en el ADR de cada área |
| H13 | Buscar la evidencia que falte (una medición o un documento) para las filas más importantes (0003, 0006, 0013) o dejar la frase «no evaluada» tal cual |
| H14 | Sustituir cada consecuencia vaga por la prueba o la medición que la respalde, o quitarla |
| H15 | No citar números de línea ni cifras de pruebas en un ADR: citar el nombre de la propiedad o de la prueba |
| H16 | Quitar del índice las dos afirmaciones falsas; escribir la regla de numeración tal como se aplicó; unificar el vocabulario de estado; documentar que `docs/etapas/` no existe |

## 6. Limitaciones asumidas (no son hallazgos)

| Limitación | Por qué no es un hallazgo |
| --- | --- |
| 0013 describe `confirmed` como reservado y sin implementar; 0015 igual | Es una decisión documentada, no una discrepancia |
| 0008 conserva la descripción de la etapa 08 («sin timeouts») dentro de un ADR marcado como parcialmente reemplazado | El *Estado* lo declara y 0016 enlaza el reemplazo |
| 0010 contiene una enmienda de la etapa 16 dentro del mismo archivo | Es la forma de corrección permitida (agregar, no borrar) |
| 0023 admite que no hay prueba automatizada del `ENV` de perfil | Está dicho como deuda en su propio ADR |
| 0019 no tiene prueba que lo custodie | Es una decisión de **no** adoptar; no hay nada que probar |
| 0024 y 0025 describen un pipeline nunca ejecutado en GitHub | 0024 lo declara en su *Estado* (H9 solo señala a los otros tres) |
| Las fechas de decisión de las etapas 01-08 salen de archivos y documentos, no de un acta | 0001-0008 lo dicen como «retrospectivo» |
| 0007 y 0019 son los ADR más débiles como «decisión arquitectónica» | Cumplen el formato, tienen alternativas y una consecuencia comprobable; no hay evidencia de que sobren |
| Los ADR que citan un valor «inicial, no calibrado» (0016, 0017, 0021) | Es una deuda con nombre, justo lo que la convención pide |

## 7. Orden sugerido de corrección

Criterio: **primero lo que un lector creería y le haría decidir mal, después lo que el documento promete y el código no cumple a medias, después lo que impide revisar, y al final lo cosmético.**

1. **H1** y **H2** (Máxima): el lector toma decisiones de correlación y de privacidad de logs a partir de documentos que el código contradice. H1 se corrige con estados y enlaces (rápido); H2 necesita un ADR nuevo.
2. **H16(d)**, el aviso falso del índice: sin esto el índice sigue afirmando que 0015 no cambió.
3. **H5**, **H3**, **H4** (Alta): afirmaciones sobre reintentos, contrato y alertas que sobreestiman lo que hay.
4. **H6**, **H7**, **H8**, **H9** (Media): precisiones que cambian qué se cree sobre exposición, paginación, restricciones y CI.
5. **H12** y **H13**: las decisiones sin documentar y las alternativas sin evidencia; no hay urgencia pero crecen.
6. **H10**, **H11**, **H14**, **H15**, **H16(a-c)**: formato, tamaño y envejecimiento.

## 8. Remediación (9 de noviembre de 2026)

Se aplicó lo de la sección 5. Dos advertencias de método: **(1)** el repositorio no tiene git, así que las correcciones de los ADR de la etapa 26 se hicieron *en el lugar* y cada uno lleva al final una nota «Corrección (etapa 27)» que dice qué decía antes; **(2)** los ADR 0010, 0012 y 0015, que son anteriores, solo cambiaron su línea de *Estado*.

| Hallazgo | Qué se hizo | Estado |
| --- | --- | --- |
| H1 | 0015: *Estado* «parcialmente reemplazado por 0018»; 0018: *Estado* y *Relacionados* lo declaran y la decisión dice de dónde sale el `correlationId` cuando no hay petición; índice y relaciones corregidos | Corregido |
| H2 | ADR **0026** (referencia de actor con HMAC y clave); 0012: *Estado* enlaza 0026 | Corregido |
| H3 | 0006 corregido (las cabeceras ya figuran en el contrato 1.4.0) | Corregido |
| H4 | 0021: nueve de las 23 reglas usan `unless … offset`; el resto, otra expresión | Corregido |
| H5 | 0016: «reintentos HTTP en proceso», referencia a 0015, la regla ArchUnit restringe una dependencia | Corregido |
| H6 | 0020: la salud es anónima en la cadena del puerto de la API (regla latente, 404 medido) | Corregido |
| H7 | 0007: se quitó la garantía de «sin filas saltadas» y se añadió el riesgo de ids confirmados tarde, marcado *[razonado]*, no reproducido | Corregido (el riesgo sigue sin reproducirse) |
| H8 | 0018: se quitó la restricción inventada | Corregido |
| H9 | 0001, 0002, 0005, 0013, 0019, 0022, 0025: lo que dependía del CI se marca «sin ejecutar»; 0022 cita la capa medida con `docker history` | Corregido |
| H10 | No se reescribieron 0010, 0012 ni 0015; el índice lo declara y fija que lo nuevo va en ADR nuevos | Aceptado por diseño |
| H11 | No se dividió ningún ADR | Aceptado por diseño |
| H12 | Dos ADR nuevos: 0026 (actor) y **0027** (JSON estricto y errores sin detalle). Las demás decisiones de la sección 4 siguen sin ADR propio | Parcial |
| H13 | Las 10 filas «no se evaluó / no se registró» se dejaron: no hay evidencia que añadir sin inventarla | Aceptado por diseño |
| H14 | Consecuencias vagas sustituidas por una prueba o quitadas | Corregido |
| H15 | Citas de línea y cifras de pruebas sustituidas por nombres; `AdrFilesTest.noAdrCitesLineNumbers` lo impide | Corregido |
| H16 | Quitadas las dos afirmaciones falsas del índice; regla de numeración, estados y nota sobre `docs/etapas/` escritas | Corregido |

### Verificación

- `AdrFilesTest` pasó de 5 a **8 pruebas**: el *Estado* de cada ADR y su fila del índice citan los mismos reemplazos; un reemplazo declarado en un ADR consta también en el *Estado* del reemplazado; ningún ADR cita números de línea. Con el índice sin «0018» en la fila de 0015 y una cita `pom.xml:123` añadida a mano, las dos pruebas **fallaron** con el mensaje esperado; restaurado, pasan. Al escribirlas aparecieron dos defectos reales que yo no había visto: la fila de 0016 no citaba 0010 y el *Estado* de 0012 no estaba en el formato que busca la prueba.
- Suite unitaria completa: **386 pruebas, 0 fallos** (`./mvnw -B -ntp -o test`). **Las pruebas de integración no se volvieron a ejecutar**: esta etapa solo cambió documentos y una prueba unitaria.
- Verificador de referencias: 146 rutas, 119 clases y 43 métodos citados; solo quedan falsos positivos conocidos (abreviaturas `docs/NN`, el rango `V1–V4` y `RestClient`, clase de Spring).
- Índice: 24 ADR; [alternativas-descartadas.md](adr/alternativas-descartadas.md) regenerado con **79 alternativas en 21 ADR**.

### Lo que sigue sin comprobarse

- H7 es un razonamiento sobre `IDENTITY` y la visibilidad entre transacciones, no una reproducción.
- Las fechas de decisión de las etapas 01–08 salen de fechas de archivo y documentos, no de un registro.
- Los workflows de los ADR 0024 y 0025 nunca se ejecutaron en GitHub.
- La auditoría revisó los ADR contra el código en esta fecha; nada impide que el código cambie y los ADR queden atrás otra vez. Lo que lo detecta hoy es la lectura, salvo los tres controles de `AdrFilesTest`.

