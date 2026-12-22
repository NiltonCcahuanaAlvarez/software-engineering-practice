# 16 — Diseño de la resiliencia: circuit breaker, reintentos y fallback

Etapa: decisión arquitectónica. **No contiene código**: define valores, orden y cambios necesarios.
Fecha: 2026-11-07. Estado: **implementado** (ver §11 para lo que difiere del diseño); pendiente de calibración con métricas (§9).

## 0. Lectura previa: el requerimiento no coincide con el repositorio

El requerimiento describe un sistema con timeouts y reintentos ya construidos. El repositorio real no los tiene. Este diseño se escribe **sobre los valores del requerimiento** (son las decisiones "ya tomadas") y la §8 lista qué hay que construir para que el repositorio llegue a esa base.

| Aspecto | Requerimiento | Repositorio real (verificado en el código) |
| --- | --- | --- |
| Paquete / ruta | `com.ejemplo.reservations`, `/v1/reservations` | `com.example.reservations`, `/api/v1/reservas` |
| Contrato del catálogo | `GET /city/{code}`; 404 = "la ciudad no existe" | `GET /cities?airportCode=`; 200 vacío = no existe; **404 = error técnico** (`CLIENT_ERROR`) |
| Timeouts del catálogo | connect 500 ms, read 2 s | **Ninguno**, por restricción explícita de la etapa 08 |
| Reintentos del catálogo | `RetryingCityCatalogClient`, 3 intentos | **Ninguno** |
| Stale-while-error 2 h | Existe en `CachingAirportCatalog` | **No existe.** La caché es cache-first con TTL 5 min (positivo) / 30 s (negativo), ADR 0010 |
| Pool Hikari | 20 conexiones, `connection-timeout` 3000 | 10 conexiones, `connection-timeout` **10000** |
| Outbox | 10 intentos, backoff 5 s→5 min, techo 6 h | **5 intentos**, backoff 30 s→30 min (±20 %), el 5.º fallo es terminal |
| PostgreSQL | 17 | 18 |
| Test ArchUnit | `HexagonalArchitectureTest` | `ArchitectureTest` |
| `api-catalog` en `compose.yaml` | Sí | No (proveedor desactivado por defecto) |

**Consecuencia que hay que decidir de forma explícita:** la etapa 08 prohibió timeouts y reintentos. Este diseño los reintroduce. Un circuit breaker que mide llamadas lentas **no funciona sin timeouts**: una llamada colgada nunca termina, así que nunca se registra como fallo ni como lenta. Por eso la restricción de la etapa 08 queda **sustituida** por esta etapa.

## 1. Inventario de dependencias, modos de falla y daño al usuario

Modos: **A** errores aleatorios · **B** lentitud · **C** caída total.

| Dependencia | Vulnerable a | Daño concreto sin protección |
| --- | --- | --- |
| Catálogo de ciudades (REST) | A, B, C | POST/PUT: hasta 7,8 s por ciudad × 8 ciudades = **62 s** (52 s con la cifra del requerimiento, 6,5 s/ciudad) con la conexión HTTP y el hilo ocupados. Bajo carga agota el semáforo y el filtro (64 concurrentes) devuelve 429 a usuarios que ni siquiera usan el catálogo |
| PostgreSQL | A, B, C | Todo el servicio. Sin fallback posible: es el sistema de registro. Una petición hace **6 adquisiciones de conexión** (POST) o **9** (PUT) |
| Redis | B, C | Redis lento (no caído) hace que cada `get` + `put` espere hasta 200 ms + 200 ms por ciudad: **3,2 s** de los 4 s del POST para un dato que no es imprescindible |
| RabbitMQ (publicación) | B, C | No afecta al usuario (outbox). Sí afecta a la entrega: hoy una caída de más de ~7,5 min **consume los 5 intentos de todos los eventos pendientes y los envía a "muertos"**, que luego exigen recuperación manual |
| Sistema de notificaciones | C | Este servicio **no lo llama**: sólo publica en el broker. Retraso de notificaciones, nunca error al usuario |
| *(no listado)* IdP: JWKS del emisor JWT | B, C | Un fallo al refrescar claves rechaza con 401 los tokens con `kid` desconocido; los tokens con claves ya en caché siguen funcionando |

## 2. ¿Circuit breaker o no?

| Dependencia | ¿Circuit breaker? | Justificación |
| --- | --- | --- |
| Catálogo | **Sí** | Es la única llamada síncrona externa en la ruta del usuario, tiene fallback útil (dato viejo) y el coste de insistir es máximo (hasta 2,5 s por intento). |
| Redis | **Sí (ligero)** | El fallo típico no es la caída (falla rápido) sino la **lentitud**: 200 ms × 2 × N ciudades. Abrir evita esperas inútiles y, sobre todo, evita que todas las instancias caigan al catálogo a la vez (estampida). |
| RabbitMQ | **Sí, en el despachador** | Su valor no es proteger al usuario sino **dejar de gastar intentos** de los mensajes mientras el broker está caído. |
| PostgreSQL | **No** | (1) No hay fallback: un circuito sólo convertiría un fallo lento en uno rápido, y eso ya lo logran los timeouts (`connection-timeout` 250 ms). (2) El fallo más frecuente es saturación del pool, no caída: abrir rechazaría peticiones a una base que está sana pero ocupada, empeorando el problema. (3) Una petición aborta en la **primera** adquisición fallida, así que el coste de una caída es un timeout por petición, no seis. |
| Notificaciones | **No** | No hay llamada síncrona. La protección es la cola con TTL y la DLQ. Si en el futuro se añade una llamada directa, aplicar la plantilla del catálogo (y reintentar con `eventId` como clave de idempotencia). |
| JWKS (IdP) | **No** | Nimbus cachea las claves; el volumen es mínimo. Hay que **fijar timeouts explícitos** (connect 500 ms, read 1 s); verificar qué valor por defecto aplica la versión usada de Spring Security, que no he comprobado. |

## 3. Tabla principal por dependencia

Todos los valores son **iniciales**. La columna "Origen" dice de dónde sale cada número; ninguno proviene de medición real, que no existe todavía (ver §9).

### 3.1 Catálogo de ciudades

| Parámetro | Valor | Origen del número |
| --- | --- | --- |
| Timeouts (por proveedor) | connect 500 ms · read 2 s | Dados por el requerimiento |
| Ventana de medición | ~~Temporal, **60 s**~~ → **por conteo, 10 llamadas** (etapa 17, H1) | 2× el tiempo abierto: el estado refleja el comportamiento reciente y no el de hace una hora |
| Llamadas mínimas | ~~**20 intentos**~~ → **5** (etapa 17, H1: con un catálogo colgado cada petición aporta un solo fallo) | Con fallos rápidos (rechazo, 503) un POST aporta hasta 24 intentos (8 ciudades × 3): una sola petición totalmente fallida abre el circuito y un fallo aislado no. Si el catálogo **cuelga**, el plazo del tramo corta tras ≈ 1 intento por petición, y hacen falta ≈ 20 peticiones concurrentes para abrir (≈ 6–7 s con 8 permisos) |
| Umbral de fallos | **50 %** | Con 3 intentos, a un 50 % de fallo por intento el éxito lógico cae a 1 − 0,5³ = 87,5 %: el reintento deja de ser suficiente y proteger al catálogo pasa a valer más |
| Llamada lenta | **> 500 ms** en **≥ 80 %** | El tramo del catálogo dura 2 s para 8 ciudades en serie = 250 ms de media. 500 ms es 2× ese margen: por encima, el itinerario ya no cabe en el presupuesto |
| Tiempo abierto | **30 s** | Igual al TTL negativo de la caché y del orden de un reinicio del contenedor del catálogo (a medir) |
| Semiabierto | **3 llamadas** de prueba, transición automática a semiabierto, espera indefinida | Tres bastan para no cerrar con un acierto de suerte y limitan el daño de las sondas fallidas (cada una puede costarle hasta 2,5 s a un usuario real). Sin límite de espera en semiabierto: con poco tráfico el circuito no se reabre sin evidencia |
| Bulkhead | **8 llamadas** simultáneas, espera 0 | Es el `maxConcurrent` que el repositorio ya usa; sobre 64 peticiones simultáneas deja al catálogo ≤ 12,5 % de la concurrencia |
| Reintentos | Sólo `GET` del catálogo · **3 intentos** (1 + 2) · espera **100 ms ×2** (≈100 y ≈200) · tope 500 ms · jitter **±50 %** | 3 intentos: con 5 % de error aleatorio el éxito es 1 − 0,05³ = 99,9875 %. Un cuarto intento añade 2,5 s que el tramo de 2 s no tiene. Las causas transitorias (reset de conexión, pausa de GC, rebalanceo del balanceador) se curan en decenas o cientos de ms |
| **Fallback** | 1.º dato **positivo** de la caché hasta **2 h** (stale-while-error). 2.º, **503** `CATALOGO_NO_DISPONIBLE` con `Retry-After` = tiempo restante del circuito (≤ 30 s) | Una ciudad que existía hace 2 h casi seguro existe hoy. Un **negativo viejo nunca se sirve**: rechazaría una reserva legítima con un "no existe" falso; el 503 es más honesto |
| **Qué ve el usuario** | Con dato viejo: **201/200 normal**, más la cabecera `X-Degraded: airport-catalog`. Sin dato: 503 con `Retry-After` | El dato viejo sólo afecta a la validación de existencia del aeropuerto; el itinerario viene de la base propia |

Decisión explícita: **no** se acepta la reserva sin validar (fail-open). Una reserva persistida con un aeropuerto sin verificar no se deshace limpiamente.

### 3.2 Redis

| Parámetro | Valor | Origen |
| --- | --- | --- |
| Timeouts | connect 200 ms · comando 200 ms | Dados por el requerimiento |
| Ventana | Temporal **10 s**, mínimo **20** llamadas | El tráfico a la caché es alto (una consulta por ciudad y petición): 10 s acumulan muestras rápido |
| Umbral | **50 %** de fallos, o **≥ 50 %** de llamadas **> 50 ms** | Un Redis local responde en ≈1 ms; 50 ms es el 25 % del timeout y ya indica degradación |
| Tiempo abierto | **15 s** · semiabierto **5** llamadas | Un reinicio de Redis dura segundos; un falso positivo sólo cuesta pasar 15 s a la copia local |
| Reintentos | **Ninguno** | Un miss es más barato que reintentar; reintentar duplicaría los 200 ms |
| **Fallback** | Circuito abierto: **copia local por instancia** (`MemoryAirportExistenceCache`, ya existe) con TTL ≤ 60 s y capacidad 1000. Fallo suelto: miss | Evita la estampida al catálogo. Es una **revisión del ADR 0010** (que rechazaba una copia local silenciosa): aquí no es silenciosa, sólo existe con el circuito abierto y emite métrica |
| **Qué ve el usuario** | Nada. Posible dato de existencia de hasta 60 s de antigüedad por instancia | Dato público; hoy no existe ningún productor de invalidaciones |

### 3.3 PostgreSQL

| Parámetro | Valor | Origen |
| --- | --- | --- |
| Circuito | **No** (ver §2) | — |
| Espera por conexión | **250 ms** (hoy 3000 en el requerimiento, 10000 en el repo) | Con un pool de 20 y consultas de milisegundos, una adquisición sana tarda < 10 ms; pasar de 250 ms indica saturación y conviene fallar rápido (a verificar con `hikaricp.connections.acquire`) |
| Tiempo por sentencia | **500 ms** | Todas las lecturas del camino son por clave primaria |
| Timeout de transacción de escritura | **750 ms** (con 250 ms de adquisición ⇒ 1,0 s) | Reserva el tramo S3 del presupuesto (§6) |
| Reintentos | **Ninguno** | Las escrituras sólo se repiten con la `Idempotency-Key`, y eso lo hace el cliente |
| **Fallback** | **Ninguno posible.** `503 SERVICIO_NO_DISPONIBLE` + `Retry-After: 5` | ADR 0010 prohíbe cachear reservas (datos personales) |
| Bulkhead | **No hace falta ahora** | El `@Scheduled` por defecto tiene un hilo, así que el outbox usa como máximo **1 conexión a la vez** y no retiene conexión mientras publica. Revisar si el despachador pasa a ser multihilo |

### 3.4 RabbitMQ (publicación vía outbox)

| Parámetro | Valor | Origen |
| --- | --- | --- |
| Timeouts | connect 3 s · confirmación 5 s | Los del repositorio (`MessagingProperties`) |
| Ventana | Por conteo, **10** publicaciones, mínimo **5** | Tráfico bajo y regular: el tiempo no es una buena ventana |
| Umbral | **60 %** de fallos o **≥ 60 %** de confirmaciones **> 2 s** | 2 s es el 40 % del timeout de confirmación; un quorum queue sano confirma en milisegundos |
| Tiempo abierto | **30 s** · semiabierto **2** llamadas | Igual al primer retraso de `RetryPolicy` (30 s) |
| Reintentos | **Ninguno dentro del proceso.** El reintento es el outbox durable | La política existente se conserva: 30 s · 2ⁿ⁻¹, tope 30 min, jitter ±20 % |
| **Fallback** | El mensaje **se queda en el outbox** sin gastar intentos (§7) | — |
| **Qué ve el usuario** | Nada en la reserva. Notificaciones con retraso igual a la caída + ≤ 30 s | Alerta si el pendiente más antiguo supera 5 min |

### 3.5 Sistema de notificaciones (consumidor externo)

Sin llamada síncrona ⇒ sin circuito ni reintento propio. Mantiene el reintento por cola con TTL (30 s, 5 rondas) y la DLQ. El usuario nunca lo percibe.

## 4. Clasificación de fallos

### 4.1 Catálogo

| Excepción / código | ¿Cuenta para el circuito? | ¿Se reintenta? | Por qué |
| --- | --- | --- | --- |
| Timeout de conexión o lectura | **Sí** | Sí, si queda presupuesto | Transitorio. Un `GET` es idempotente |
| Conexión rechazada / reset | **Sí** | Sí | Transitorio, falla rápido |
| 502 / 503 / 504 | **Sí** | Sí | Fallo de infraestructura intermedia o del propio servicio |
| 500 | **Sí** | **No** | Suele ser un defecto determinista; reintentar sólo añade carga a un servicio que ya falla |
| 429 | **Sí** | **No** | Pide que se le dé aire; el `Retry-After` suele exceder el presupuesto |
| **404 `GET /city/{code}`** (contrato del requerimiento) | **No** | **No** | Es una respuesta de negocio: "no existe". Se cachea como negativo 30 s |
| Otros 4xx (400, 401, 403, 405) | **No** | **No** | Determinista: culpa de nuestra petición o credencial. Abrir el circuito no lo arregla. Genera alerta propia (`catalog.client_error`) |
| 200 con cuerpo inválido, tipo incorrecto o > 64 KiB | **Sí** | **No** | Un proxy devolviendo HTML con 200 indica proveedor enfermo, pero repetir da lo mismo |
| Rechazo del bulkhead (`SATURATED`) | **No** | **No** | Es nuestro propio límite, no la salud del catálogo |
| Circuito abierto (`CIRCUIT_OPEN`) | **No** | **No** | La llamada no se ejecutó. Va directo al fallback |
| Timeout **acortado por el presupuesto** | **No** | **No** | Ambiguo: el catálogo pudo haber respondido a los 400 ms. Contarlo daría falsos positivos |

> Hoy `RestCityLookupClient` trata el 404 como `CLIENT_ERROR`. Con el contrato del requerimiento debe devolver `false`.

### 4.2 Redis, RabbitMQ y PostgreSQL

| Dependencia · fallo | ¿Cuenta? | ¿Se reintenta? | Por qué |
| --- | --- | --- | --- |
| Redis · timeout de comando o conexión | Sí | No | Reintentar cuesta más que un miss |
| Redis · comando lento (> 50 ms) | Cuenta como lento | No | Señal temprana de degradación |
| Broker · conexión, handshake o confirmación vencida | Sí | Por outbox, **sin gastar intento si el circuito está abierto** | Transitorio |
| Broker · mensaje no enrutable (`UNROUTABLE`) | **No** | Por outbox (hoy se trata como transitorio) | El broker está sano; es un problema de topología. Recomendado clasificarlo aparte |
| Broker · JSON no decodificable | No | No (`PERMANENT`) | Determinista: un reintento no lo arregla |
| Postgres · pool agotado (`SQLTransientConnectionException`) | n/a (sin circuito) | No | 503 inmediato con `Retry-After` |
| Postgres · violación de unicidad de idempotencia | n/a | No | Es negocio: 409 `CLAVE_IDEMPOTENCIA_UTILIZADA` |
| Postgres · conflicto de versión optimista | n/a | No | Es negocio: 409 `REVISION_DESACTUALIZADA` |

**Cómo se distingue en el código:** el cliente HTTP traduce cada resultado a `ExternalCatalogException.Kind` (ya existe). La librería de resiliencia se configura con `recordException` / `ignoreExceptions` y un predicado sobre `Kind` y el código HTTP. Esa traducción vive sólo en `infrastructure`.

## 5. Orden de los decoradores

Del más externo al más interno:

```
Caché (CachingAirportCatalog)           <- hit fresco: fin. Fallo técnico del origen: dato viejo (fallback)
   └─ Reintentos (3 intentos)           <- ignora CIRCUIT_OPEN, SATURATED, DEADLINE y errores no transitorios
        └─ Circuit breaker              <- cuenta CADA intento real contra el catálogo
             └─ Bulkhead (8)            <- cuenta sólo llamadas HTTP en vuelo
                  └─ RestCityLookupClient (connect 500 ms · read min(2 s, restante))
```

Redis: `ResilientAirportExistenceCache` (fallo → miss / copia local) → circuit breaker → Lettuce.
RabbitMQ: `OutboxDispatcherService` → `CircuitBreakingEventPublisher` → `RabbitEventPublisher`.

**Este orden difiere del que sugiere el requerimiento** (caché, circuito, reintento, cliente) y coincide con el orden por defecto de Resilience4j (Retry → CircuitBreaker → … → Bulkhead). Razones:

1. **Qué se cuenta.** Con el reintento *por dentro*, el circuito registra una sola salida por llamada lógica, ya agotados los 3 intentos. Con el reintento *por fuera*, registra cada intento real: mide la carga que de verdad llega al catálogo, que es lo que el circuito debe proteger.
2. **Velocidad de apertura.** En una caída total, por dentro hacen falta 20 llamadas lógicas = 60 intentos (3× la carga sobre un servicio enfermo, justo cuando está caído). Por fuera bastan 20 intentos. Con 8 permisos y 2,5 s por intento colgado, ≈ 6–7 s; con rechazo inmediato, < 1 s.
3. **Corte inmediato.** Por fuera, si el circuito se abre a mitad de una secuencia de reintentos, la siguiente llamada recibe `CIRCUIT_OPEN`, que el reintento ignora: no se duerme hasta agotar los intentos.
4. **Medición de lentitud.** Por dentro, el tiempo de espera entre intentos se sumaría a la duración medida y produciría falsas llamadas lentas.
5. **Semiabierto.** Por dentro, 3 sondas serían hasta 9 llamadas reales.
6. **El bulkhead va pegado al cliente** para contar sólo conexiones realmente en uso. Su rechazo no cuenta ni se reintenta: reintentar una saturación sólo añade carga.
7. **La caché va fuera de todo** porque un acierto no debe pagar nada, y porque es la única capa que posee el dato viejo para el fallback.

**Coste de la decisión:** los errores aleatorios cuentan crudos (5 % por intento, no 0,01 %). Sigue muy por debajo del umbral del 50 %, así que no abre el circuito.

## 6. Presupuesto de latencia del peor caso

### 6.1 Hoy (sin el diseño)

| Tramo | Cálculo | Peor caso |
| --- | --- | --- |
| Catálogo, una ciudad | 3 × (0,5 + 2,0) + 0,1 + 0,2 | 7,8 s (6,5 s con la cifra del requerimiento) |
| Catálogo, 8 ciudades en serie | 8 × 7,8 | **62,4 s** |
| PostgreSQL con pool saturado | 6 adquisiciones × 3 s | 18 s |

No existe techo del pedido: ese es el riesgo.

### 6.2 Con el diseño: plazo por petición

Se introduce un **plazo (`RequestDeadline`)** fijado al entrar la petición. Cada capa lo consulta antes de empezar y **no inicia una llamada si queda menos de 300 ms**. El timeout de lectura de cada intento es `min(2 s, restante − reserva de escritura)`.

**POST `/api/v1/reservas`** — plazo **4,0 s**, techo observable **4,5 s**

| Tramo | Llamadas | Tope por llamada | Presupuesto | Cómo se impone |
| --- | --- | --- | --- | --- |
| S1 · lecturas previas (identidad, permisos, usuario, itinerario, pasajeros) | 5 | 250 ms de espera + 500 ms de sentencia | 1,0 s | `connection-timeout`, timeout de sentencia y verificación del plazo antes de cada una |
| S2 · catálogo (hasta 8 códigos, **un solo tramo para todo el itinerario**) | ≤ 8 × 3 intentos | connect 0,5 s + read `min(2 s, restante)` | **2,0 s** | Plazo restante. Los códigos que no entran se resuelven con dato viejo o fallan con 503 |
| S3 · transacción de escritura | 1 | 250 ms + 750 ms | 1,0 s **reservado** | S2 nunca consume los últimos 1,0 s |
| **Total** | | | **4,0 s** | |

Techo: 4,0 s del plazo + el mayor sobrepaso posible de una conexión HTTP (0,5 s, porque el connect-timeout es estático) = **4,5 s**.
Con el circuito abierto S2 ≈ 0 ms. Con todo en caché y todo sano el objetivo (no medido) es p99 < 150 ms.

**PUT `/api/v1/reservas/{id}`** — plazo **4,5 s**, techo **5,0 s**. S1 = 1,5 s porque hoy hace **9 adquisiciones** (la misma reserva se lee 3 veces: controlador, `AuthorizedReservationService.find`, `ReservationService.current`). S2 = 2,0 s y S3 = 1,0 s como en el POST. Si se eliminan las lecturas duplicadas (≤ 5 adquisiciones), el plazo baja a 4,0 s.

**DELETE** — sin catálogo. S1 (4 adquisiciones) 1,0 s + S3 1,0 s ⇒ plazo **2,0 s**, techo 2,5 s.

**Qué se recortó para que cuadre:** el tramo de catálogo pasa de "por ciudad" a "por pedido" (2,0 s); el `connection-timeout` baja de 3000/10000 ms a 250 ms; se reservan 1,0 s para escribir; y el cuarto intento del catálogo queda descartado por no caber.

**Debilidad estructural:** 8 ciudades *en serie* son el motor del presupuesto (cada ciudad sin caché debe resolverse en ≈250 ms de media). La mejora real es resolver los códigos distintos **en paralelo** (hilos virtuales de Java 21, con el bulkhead limitando) o con una consulta por lote si el catálogo la ofrece. No forma parte de este diseño porque exige conocer el API real.

## 7. Interacción con lo ya construido

| Pieza | Decisión | Detalle |
| --- | --- | --- |
| Stale-while-error del catálogo | **Se conserva** (en el repo real: **se construye**) | Entrada con vencimiento blando (5 min) y duro (2 h). Con el circuito abierto se sirve al instante en lugar de tras pagar 6,5 s. Sólo positivos |
| Fallback en memoria de la caché | **Se conserva y se extiende** | El modo "Redis desactivado por configuración" no cambia. Se añade el modo "circuito abierto" con TTL ≤ 60 s |
| `ResilientAirportExistenceCache` | **Se conserva** | Sigue convirtiendo errores en miss; el circuito va por dentro |
| Outbox durable | **Se conserva íntegro** | Es el reintento del broker. Cambia sólo la contabilidad de intentos (abajo) |
| `BoundedRemoteAirportCatalog` (semáforo) | **Se conserva como bulkhead** | Evita sumar un módulo más de librería |
| `RemoteFirstAirportCatalog` y `CityLookupCache` | **Quedan redundantes** | Código de referencia que el ADR 0010 ya declaró fuera del cableado. Eliminar |

**El cambio más importante del outbox.** Hoy cada fallo de publicación consume un intento y el 5.º es terminal. Con la secuencia 30 s, 60 s, 120 s, 240 s, **una caída del broker de ≈ 7,5 min deja todos los eventos pendientes como "muertos"**. Para un bloqueo de red (no un rechazo inmediato) cada intento tarda hasta 3 s, así que un lote de 50 mantiene el único hilo del planificador hasta 150 s.

Con el circuito:
1. Circuito abierto ⇒ el publicador lanza `DeliveryFailure.Kind.UNAVAILABLE` (nuevo; no importa ninguna librería).
2. El despachador **libera el mensaje sin incrementar `attempts`**, reprograma a +30 s y **corta el lote**.
3. Los intentos sólo se gastan por fallos con el broker disponible (mensajes problemáticos).

Resultado: una caída de horas no manda nada a "muertos"; al volver el broker se drena el pendiente.

**Señales de degradación (el fallback no miente en silencio):**
- Métricas: `resilience4j.circuitbreaker.state` por dependencia; `reservations.catalog.fallback{reason=circuit_open|error|saturated|deadline}`; `reservations.outbox.released`; `reservations.deadline.exceeded{phase}`.
- Registro con nivel WARN, limitado a una vez por código y minuto, al servir dato viejo.
- Cabecera de respuesta `X-Degraded: airport-catalog` cuando la validación usó dato viejo.
- Alertas sugeridas: circuito abierto > 2 min; fallback del catálogo > 0 durante 10 min; pendiente más antiguo del outbox > 5 min.

**Recuperación automática:** los tres circuitos pasan solos de abierto a semiabierto y vuelven a cerrar si las sondas tienen éxito. Ninguno requiere intervención manual.

## 8. Qué cambia en el código

| Paquete | Se conserva | Se reemplaza / modifica | Se agrega |
| --- | --- | --- | --- |
| `domain` | Todo | — | — |
| `application` | Puertos y casos de uso | `ExternalCatalogException.Kind`: añadir `CIRCUIT_OPEN`, `DEADLINE`; `permitsCacheFallback` los incluye. `DeliveryFailure.Kind`: añadir `UNAVAILABLE`. `OutboxDispatcherService`: ante `UNAVAILABLE` libera y corta el lote. `DispatchStore`: nuevo método `released` (no incrementa intentos) | — |
| `infrastructure.adapter.out.airport` | `CityLookupClient`, `BoundedRemoteAirportCatalog` | `RestCityLookupClient`: 404 ⇒ `false` (contrato del requerimiento), timeouts, lectura por intento limitada al plazo. `CachingAirportCatalog`: vencimiento blando/duro y fallback. `AirportProviderProperties`: bloques de timeouts, reintentos y circuito | `RetryingCityLookupClient`, `CircuitBreakingCityLookupClient` |
| `infrastructure.adapter.out.cache` | `AirportExistenceCache` y sus implementaciones | `ResilientAirportExistenceCache`: circuito y copia local | — |
| `infrastructure.adapter.out.messaging` | `RabbitEventPublisher` | — | `CircuitBreakingEventPublisher` |
| `infrastructure.adapter.out.persistence` | Adaptadores y mapeos | Verificación del plazo antes de cada transacción; `TransactionTemplate` de escritura con timeout 750 ms; `connection-timeout` 250 ms. Opcional: eliminar las lecturas duplicadas del PUT | — |
| `infrastructure.adapter.in.rest` | Controlador y DTOs | `ReservationExceptionHandler`: `DEADLINE`/`CIRCUIT_OPEN` ⇒ 503 con `Retry-After` | `RequestDeadlineFilter`; filtro de la cabecera `X-Degraded` |
| `infrastructure.config` | Configuración existente | Cableado en el orden de §5 | `ResilienceConfiguration` (registros, propiedades `reservations.resilience.*`, enlace con Micrometer) |
| `pom.xml` | — | — | `resilience4j-circuitbreaker`, `resilience4j-retry`, `resilience4j-micrometer` (2.x; fijar la última estable al implementar). **Sin** el starter de Spring Boot ni anotaciones: el cableado es programático y explícito |
| Pruebas | `ArchitectureTest` | — | Regla ArchUnit: ninguna clase de `domain` ni `application` depende de `io.github.resilience4j..`. Pruebas con un servidor HTTP local (como ya hace `RestCityLookupClientTest`) para los tres modos de falla; pruebas con reloj controlado para las transiciones del circuito |

`ArchitectureTest` seguirá en verde: todo lo nuevo está en `infrastructure` y `application` solo gana dos valores de enumeración y un método de puerto, sin tipos de la librería.

### Criterios de aceptación

1. Catálogo con respuestas de 3 s ⇒ el POST responde ≤ 4,5 s (con dato viejo o 503), nunca más.
2. Catálogo caído ⇒ el circuito abre tras 20 intentos; mientras está abierto el POST con dato viejo tarda < 200 ms.
3. Tras 30 s y 3 sondas correctas el circuito cierra sin intervención.
4. Broker caído 30 min ⇒ 0 eventos pasan a "muertos"; al volver, se drena el pendiente.
5. Redis lento (150 ms por comando) ⇒ el circuito abre y el POST deja de pagar 400 ms por ciudad.
6. Un 404 del catálogo no incrementa el contador de fallos.

## 9. Qué falta medir y cómo ajustar

Ningún número de este documento viene de una medición. Antes de darlos por buenos:

| Medir | Para ajustar | Regla |
| --- | --- | --- |
| p50 y p99 del catálogo, y tiempo de reinicio de su contenedor | "Llamada lenta" (500 ms) y tiempo abierto (30 s) | Lenta = 2× p99 sano, pero nunca por encima de `plazo del tramo / ciudades sin caché típicas` |
| Ciudades sin caché por pedido (histograma) | Tramo S2 (2,0 s) | Si el p95 es ≤ 2, S2 puede bajar a 1,0 s |
| `hikaricp.connections.acquire` p99 | `connection-timeout` (250 ms) | 25× el p99 sano |
| Latencia de Redis (p99) | Umbral de lentitud (50 ms) | 10× el p99 sano |
| Tiempo en que un evento queda pendiente | Alertas del outbox | Umbral = 5× el p99 |

## 10. Decisiones abiertas

1. **Reintroducir timeouts y reintentos en el catálogo** revierte la restricción de la etapa 08. Se requiere confirmación.
2. **Servir dato viejo ante 401/403 del catálogo.** Hoy `permitsCacheFallback` lo excluye. Mantener la disponibilidad mientras se rota una credencial parece preferible, pero enmascara un error de configuración si no hay alerta.
3. **Copia local con el circuito de Redis abierto** modifica el ADR 0010 y debe reflejarse allí.
4. **Paralelizar la validación de ciudades** queda fuera y es la mejora de mayor efecto sobre el presupuesto.
5. **Contrato real del catálogo.** El requerimiento habla de `GET /city/{code}`; el repositorio, de `GET /cities?airportCode=`. El diseño de 404 depende de cuál sea el correcto.

## 11. Implementación: qué quedó y en qué difiere del diseño

Implementado el 2026-11-07. Resolución de las decisiones abiertas de §10: (1) se **revierte** la restricción de la etapa 08 (timeouts y reintentos); (2) **no** se sirve dato viejo ante 401/403 (se mantiene `permitsCacheFallback`); (3) ADR 0010 enmendado; (4) la validación en paralelo queda fuera; (5) se **mantiene el contrato real del repositorio** (`GET /cities?airportCode=`, 404 = error técnico) porque el catálogo real aún no existe.

| Tema | Diseño | Implementado | Motivo |
| --- | --- | --- | --- |
| Orden de decoradores | Caché → reintentos → circuito → bulkhead → HTTP | Caché → **bulkhead (por llamada lógica)** → reintentos → circuito → recorte por plazo → HTTP | Reutiliza `BoundedRemoteAirportCatalog`, que ya existía y está probado. La plaza se retiene durante la espera entre intentos (≤ 300 ms). Un rechazo del bulkhead sigue sin contar ni reintentarse |
| Dato viejo | Vencimiento blando/duro en la caché | Almacén **por instancia** de "último positivo conocido" en `CachingAirportCatalog` | Evita reescribir las estructuras y el script Lua de Redis. Contrapartida: tras un reinicio empieza vacío |
| Transacción de escritura | Timeout 750 ms | **1 s** (`TransactionTemplate.setTimeout` sólo admite segundos). La reserva de escritura del plazo pasa a **1,25 s** (250 ms de espera por conexión + 1 s) | Granularidad de Spring |
| Topes de lectura | 500 ms por sentencia | **1 s** (`jakarta.persistence.query.timeout`, `spring.jdbc.template.query-timeout`, `timeout = 1` en transacciones de lectura) | Hibernate y `JdbcTemplate` redondean a segundos |
| Techo del POST | 4,5 s | Plazo 4,0 s + sobrepaso máximo de **una** llamada ya iniciada: ≈ 1,0 s de una lectura o 0,5 s de conexión HTTP ⇒ **≈ 5,0 s** | Consecuencia de los dos puntos anteriores; PUT ≈ 5,5 s y DELETE ≈ 3,0 s. Las cifras de §6 deben leerse con esta corrección |
| Presupuesto del catálogo | `min(2 s, restante − 1,0 s)` | `min(2 s, restante − 1,25 s)` | Mismo motivo |
| Métricas | `deadline.exceeded`, `outbox.released` | **No implementadas.** Sí: `reservations.circuit.state`, `reservations.circuit.rejected`, `reservations.retry.attempts`, `reservations.catalog.fallback{reason}`, `reservations.cache.local_fallback` | Se priorizó lo que revela un circuito abierto o un dato viejo. El plazo agotado devuelve 503 `PLAZO_AGOTADO` |
| Lecturas duplicadas del PUT | Opcional | **No tocado** (siguen 9 adquisiciones) | Fuera del alcance acordado; mejora pendiente |
| Contrato OpenAPI | — | No se actualizó para `Retry-After` ni `X-Degraded` | Pendiente |

### Propiedades nuevas (`reservations.resilience.*`)

`budget.{post,put,delete,read}`, `catalog-retry.{max-attempts,initial-wait,multiplier,max-wait,jitter}`, `catalog-breaker.{window-seconds,minimum-calls,failure-rate,slow-call,slow-rate,open-wait,half-open-calls}`, `redis-breaker.*` (+ `local-ttl`), `broker-breaker.{window-calls,...}`, `stale.{ttl,capacity}`, y `reservations.airport-provider.{connect-timeout,read-timeout}`. El `connection-timeout` de Hikari se controla con `DB_CONNECTION_TIMEOUT_MS` (250 ms por defecto; es el mínimo que admite Hikari).

### Enmienda — etapa 17 (ola 1)

El circuito del catálogo pasó a ventana **por conteo (10 llamadas, mínimo 5)**: con un catálogo que no contesta cada petición registra un solo fallo y la ventana temporal con mínimo de 20 llamadas en 60 s no se abría salvo con ≥ 0,33 peticiones/s. Los reintentos conservan la causa real del fallo en lugar de informar `DEADLINE`. Los fallos de PostgreSQL en lecturas se responden como 503 con `Retry-After`; el 503 de un error permanente del catálogo ya no lo lleva. La descarga de claves JWKS tiene timeouts y tolera caídas. Detalle y verificación en `docs/17-auditoria-resiliencia.md` §9. La fila de la tabla de §11 "Techo del POST" debe leerse con una consulta más a la base (la búsqueda por clave de idempotencia): 7 conexiones por POST.

### Enmienda — etapa 18

La fila de §11 "Métricas" quedó parcialmente superada: `reservations.deadline.exceeded` **sí está implementada** (contador del manejador de errores); `reservations.outbox.released` sigue sin existir (la liberación se ve en `reservations.messaging.pending` y `.oldest.seconds`). El circuito de Redis pasó a ventana por conteo (10 llamadas, mínimo 5) y toda la espera a Redis de una petición está limitada a 300 ms. Los números definitivos y su trazabilidad están en `docs/18-implementacion-resiliencia.md`.

### Enmienda — ola 3 de la auditoría (H10)

La espera por conexión de §4/§6 (250 ms con pool de 10) **no se sostuvo al medirla**: con 64 lecturas concurrentes y la base sana devolvía 503 a entre 24 y 46 de las 64. Pasó a **1000 ms con pool de 20** (`docs/17-auditoria-resiliencia.md` §11). Consecuencia para el presupuesto de §6: la reserva de escritura sigue en 1,25 s, pero bajo un pool saturado un paso puede exceder esa reserva hasta 750 ms.
