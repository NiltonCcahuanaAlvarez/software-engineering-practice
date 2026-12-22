# 17 — Auditoría de la resiliencia: circuitos, fallbacks y reintentos que no hacen lo que dicen

Etapa: revisión. Fecha: 2026-11-07. **Este documento identifica y ordena; no contiene código de solución** (la remediación es el paso siguiente).

## 0. Método, alcance y advertencias

**Qué se auditó.** El código real del repositorio tras implementar la etapa 16, con la suite verde antes de empezar (216 pruebas unitarias y 43 de integración contra PostgreSQL, Redis y RabbitMQ reales de `compose.yaml`).

**Cómo se obtuvo la evidencia.** Cada hallazgo apunta a `archivo:línea`. Además se ejecutaron **cuatro experimentos reales** y se eliminaron después (el repositorio quedó idéntico: se comprobó el hash del único archivo modificado). Cada afirmación del documento está marcada:

| Marca | Significa |
| --- | --- |
| **MEDIDO** | Salió de un experimento ejecutado (§8) |
| **CÓDIGO** | Se deduce de leer el código; no se ejecutó |
| **INFERIDO** | Plausible pero sin prueba; la tabla de detección dice cómo confirmarlo |

**El requerimiento de esta etapa no describe este repositorio.** Se audita el repositorio real. Diferencias relevantes (verificadas):

| El requerimiento dice | El repositorio tiene |
| --- | --- |
| `RestCityCatalogClient`, `RetryingCityCatalogClient`, `Sleeper` inyectable | `RestCityLookupClient`, `RetryingCityLookupClient` (con `Retry` de Resilience4j, sin `Sleeper`) |
| `AirportCatalogUnavailableException` / `IntegrationException`; 404 = `Optional.empty()` | `ExternalCatalogException.Kind`; **404 = `CLIENT_ERROR`**, 200 vacío = no existe |
| TTL positivo 30 min, negativo 5 min | 5 min / 30 s (`AirportCacheProperties`) |
| `RedisCacheStore`, `MeteredCacheStore`, `InMemoryCacheStore` | `RedisAirportExistenceCache`, `ResilientAirportExistenceCache`, `CircuitBreakingAirportExistenceCache`, `MemoryAirportExistenceCache` |
| `LoggingEventPublisher`, `UnavailableDeadLetterQueue` | No existen; sin broker, `MessagingConfiguration` instala un publicador que falla como transitorio |
| Outbox: 10 intentos, 5 s→5 min, techo 6 h | **5 intentos**, 30 s→30 min, ±20 % (`RetryPolicy.java:8-9`) |
| Consumidor con cola de espera TTL (`retry-delay: 30s`) | `RabbitNotificationConsumer` retiene el mensaje sin ack; backoff `1<<fallos` s, máx. 60 s |
| `application.yml`, hilos virtuales, `server.shutdown: graceful` (25 s), Hikari de 20 | **`application.properties`; sin hilos virtuales; sin apagado ordenado** (búsqueda sin resultados en `src/main/resources`); Hikari de **10** con `connection-timeout` **250 ms** |

Los números del §3 usan los valores reales de `application.properties` y de los `@DefaultValue` del código.

## 1. Tabla de hallazgos

Severidad por impacto en el usuario y el negocio, no por facilidad de arreglo.

| # | Hallazgo | Categoría | Evidencia | Impacto | Severidad |
| --- | --- | --- | --- | --- | --- |
| H1 | **El circuito del catálogo no se abre con un catálogo colgado salvo con tráfico alto.** Un POST contra un catálogo que acepta la conexión y no contesta registra **un solo fallo** en el circuito: el primer intento (2 s) cuenta, el segundo queda recortado por el plazo y se clasifica `DEADLINE`, que se ignora. Abrir exige 20 llamadas en 60 s ⇒ ≥ 0,33 peticiones/s **con fallo de caché**, por instancia | circuito | `ResilienceProperties.java:34` (ventana 60 s, mín. 20); `FailurePolicies.java:61-62` y `catalogFailure` (`DEADLINE → false`); `BudgetedCityLookupClient.java:23-31`. **MEDIDO (X2)**: 4 peticiones seguidas ⇒ circuito `CLOSED`, 1 fallo por petición, **2 766 / 2 759 / 2 760 / 2 788 ms** cada una, error final `DEADLINE` | Durante toda la caída, cada POST/PUT con un aeropuerto sin caché espera ≈ 2,8 s y termina en 503 (o en 201 lento con dato viejo). Mantiene ocupadas las 8 plazas del bulkhead (2 s cada una). El circuito está diseñado para evitar justo esto | **Alta** |
| H2 | **Los fallos de PostgreSQL en la ruta de lectura salen como 500 `ERROR_INTERNO`, sin `Retry-After`.** Sólo la escritura traduce a la excepción de dominio que se mapea a 503 | fallback / errores | `ReservationPersistenceAdapter.java:40-42` (`findById` sin captura) frente a `:51-53`; `BookingCatalogPersistenceAdapter` e `IdentityAccessPersistenceAdapter` sin captura; `ReservationExceptionHandler.java:56` (sólo `PersistenceException` de dominio ⇒ 503) y `:61-62` (todo lo demás ⇒ 500). **MEDIDO (X3)**: lectura bloqueada ⇒ `QueryTimeoutException` (Spring) a los 1 046 ms; escritura bloqueada ⇒ `PersistenceException` de dominio a los 1 111 ms | 5 de las 6 consultas de un POST y 8 de las 9 de un PUT, más todos los GET, fallan como 500 si la base se cae o se satura. Un 500 se lee como defecto: los clientes no reintentan, las alertas apuntan al código y no a la base, y contradice lo diseñado (503 + `Retry-After: 5`) | **Alta** |
| H3 | **La descarga de claves JWKS no tiene timeout y bloquea a todas las peticiones.** El decodificador se construye con el cliente por defecto de Spring Security (`new RestTemplate()` sin timeouts) | recursos / latencia | `SecurityConfiguration.java:31`; bytecode de `spring-security-oauth2-jose 6.5.11` (`JwkSetUriJwtDecoderBuilder` crea `RestTemplate()` sin argumentos); `RequestSafetyFilter.java:52` y `SecuritySettings.java:7` (64 plazas). **MEDIDO (X5)**: con la caché de claves vacía, **3 peticiones concurrentes ⇒ 0 terminaron en 6 s y sólo hubo 1 petición al JWKS** (las demás esperan tras la primera) | Si el IdP se queda colgado cuando expira la caché de claves (o se rota una clave), **toda la API deja de responder**: cada petición retiene un hilo y una plaza; al llegar a 64, todos reciben 429. No cuenta contra el plazo de 4 s, no tiene circuito ni métrica. Es una dependencia saliente que el diseño no listó | **Alta** |
| H4 | **Un POST con resultado ambiguo no es recuperable.** Repetir la misma `Idempotency-Key` devuelve 409 y no la reserva original; el servidor envía `Retry-After` en sus 503; y no hay apagado ordenado, así que cada despliegue corta POSTs en vuelo | reintentos / idempotencia | `ReservationExceptionHandler.java:46-49` (409 `CLAVE_IDEMPOTENCIA_UTILIZADA`); `:56-59` (503 + `Retry-After: 5`); `ReservationPersistenceAdapter.java:51-53`; `PostgresPersistenceIT.java:102` (el segundo POST con la misma clave **espera** 409); `application.properties` sin `server.shutdown` (búsqueda en `src/main/resources`: sin resultados). El 409 está documentado (OpenAPI, ADR 0012); su interacción con lo anterior no | Si la reserva se confirma pero el cliente no recibe la respuesta (corte de red, despliegue, fallo tras el commit), el reintento con la misma clave recibe 409 y el cliente no obtiene el identificador; si lo reintenta con clave nueva, **reserva dos veces** | **Alta** |
| H5 | **Los waiters coalescidos heredan el fallo del cargador y no respetan su propio plazo.** El presupuesto vive en el hilo del cargador, pero el resultado se comparte con todos | anidamiento / concurrencia | `CachingAirportCatalog.java:58` (`running.join()` sin límite) y `:85` (`completeExceptionally`). **MEDIDO (X1)**: cargador sin presupuesto ⇒ `DEADLINE`; un waiter con **4 s de plazo sano recibió también `DEADLINE`**; otro waiter con 1,0 s de plazo **esperó 1 617 ms** y volvió con 0 ms restantes | Al vencer la entrada de un aeropuerto popular, una ráfaga de peticiones sanas falla a la vez porque una (la que cargaba) iba justa de tiempo. Pasa justo cuando la base va lenta. Los waiters además rompen el techo del plazo | Media |
| H6 | **Un fallo de observabilidad completo:** no hay forma de saber, sin entrar al servidor, cuándo se abrió un circuito, hace cuánto, ni por qué salió un 503 | observabilidad | `ResilienceConfiguration.java:57-63` (sólo estado y rechazos; sin `onStateTransition`, sin tasa de fallos ni lentas, sin instante del cambio); `ReservationExceptionHandler.java:16-21` (el 503 del catálogo no deja log ni métrica por causa); `MessagingScheduler.java:14-15` y `RabbitNotificationConsumer.java:21-24` (traga toda excepción sin registro); `docs/16-resiliencia.md` §4.1 promete la alerta `catalog.client_error`: **no existe** (búsqueda en `src/main`). **MEDIDO (X2)**: con el catálogo colgado, el motivo del fallback sería `deadline` y no `error` | Se puede responder "¿está abierto?" (con token `operations:read`), "¿cuántos reintentos?" y "¿cuántos fallbacks?" (parcial); **no** "¿desde cuándo?" ni "¿cuántos 503 y por qué?". Un fallo de credencial del catálogo es invisible | Media |
| H7 | **Un Redis colgado consume todo el plazo del POST antes de que el circuito abra.** Cada ciudad sin caché hace **3 operaciones Redis** (`get`, segundo `get` tras ganar la carga, `put`), 24 por un itinerario de 8 ciudades, de 250 ms cada una; no pasan por el plazo. Además, la cola de comandos de Lettuce no tiene límite configurado | recursos | `CachingAirportCatalog.java:53,64,81` (tres accesos a la caché por ciudad: `get`, segundo `get`, `put`); `AirportRedisConfiguration.java:19,21` (250 ms por defecto; `ClientOptions` sin `disconnectedBehavior` ni `requestQueueSize`); `ResilienceProperties.java:44` (mín. 20 llamadas). **CÓDIGO** | Con Redis colgado y catálogo y base sanos, un POST con caché fría gasta ≈ 1 s por ciudad y **falla en la 4.ª ciudad** (503) por plazo agotado; hacen falta ≈ 1–2 POST para abrir el circuito. La acumulación de comandos en la cola es **INFERIDA**: no se midió | Media |
| H8 | **Un evento no enrutable abre el circuito del broker y detiene los eventos sanos.** `UNROUTABLE` se lanza dentro del `try`, se captura como `Exception`, cierra la conexión y se clasifica transitorio | circuito / backoff | `RabbitEventPublisher.java:54-55`; `FailurePolicies.brokerFailure` (`TRANSIENT` cuenta); `ResilienceProperties.java:57` (mín. 5, 60 %); `docs/16-resiliencia.md` §4.2 recomendaba clasificarlo aparte y no se hizo. **CÓDIGO** | Con 5 mensajes sin binding (deriva de topología) el circuito se abre 30 s, reconecta en cada fallo y los mensajes sanos esperan. Hoy es latente: los tipos de evento son fijos y están todos enlazados | Baja |
| H9 | **Un mensaje que falla siempre bloquea la cola del consumidor.** El mensaje se retiene sin ack y se reintenta cada ≤ 60 s para siempre; no hay contador por mensaje ni cuarentena | reintentos | `RabbitNotificationConsumer.java:16-23` (`pending` se conserva; `failures` sólo escala el retardo); `:22` (sin jitter). Hoy cuesta provocarlo: `IntegrationEvent.java:17` valida los identificadores con una expresión estricta. **CÓDIGO** | Cualquier excepción determinista futura en `receive` detiene todas las notificaciones, sin log ni métrica | Baja |
| H10 | **`connection-timeout` de 250 ms con un pool de 10 y 64 solicitudes concurrentes.** Una ráfaga legítima agota la espera con la base sana; y crear una conexión TLS (`sslmode=verify-full` en producción) puede superar 250 ms. Como la lectura no traduce el error (H2), todo esto sale como 500 | latencia | `application.properties:16,18`; `SecuritySettings.java:7`; `ProductionSecurityGuard.java` (exige `verify-full`). En local no se ejercita. **INFERIDO** | 500 durante ráfagas y tras reiniciar PostgreSQL, hasta que el pool se rellena | Media |
| H11 | **Sin jitter en dos esperas:** la pausa fija de 30 s tras `UNAVAILABLE` y el backoff del consumidor (`1L<<fallos`). Varias instancias se sincronizan | backoff | `OutboxDispatcherService.java:6` y `:19`; `RabbitNotificationConsumer.java:22`. **CÓDIGO** | Todos los circuitos pasan a semiabierto y todos los mensajes liberados quedan elegibles en el mismo instante. El lote de 50 secuencial limita el daño | Baja |
| H12 | **Un solo hilo planificador comparte despachador, consumidor y trabajador.** Un broker lento retrasa también el procesamiento del inbox | recursos | `MessagingScheduler.java:12-15`; sin propiedad `spring.task.scheduling.pool.size` (tamaño por defecto: 1). Hasta que el circuito abre (≥ 5 llamadas) pueden pasar ≈ 25 s con confirmaciones de 5 s. **CÓDIGO** | Latencia de notificaciones; nunca afecta a una reserva | Baja |
| H13 | **El cuerpo de la petición se lee dentro del permiso de concurrencia.** Un cliente lento retiene una de las 64 plazas | recursos | `RequestSafetyFilter.java:52,55` (`tryAcquire` y luego `readNBytes`); el conector de Tomcat no tiene timeout configurado en el repositorio. **CÓDIGO** | 64 conexiones lentas dejan a la API en 429 para todos. Es de seguridad más que de dependencias; se lista por su efecto de agotamiento | Baja |

## 2. Tabla de detección

Todas las pruebas corren con `compose.yaml` + `mvnw verify`; ninguna usa infraestructura de pago. "Ejecutado" indica que se corrió en esta auditoría.

| Hallazgo | Prueba concreta | Resultado esperado si está bien | Resultado esperado si está mal |
| --- | --- | --- | --- |
| H1 | Servidor JDK `HttpServer` que acepta y no contesta, el circuito real, **N = 6** peticiones de 4 s de plazo con 8 ciudades sin caché. **Ejecutado (X2)** con N = 4 | El circuito está `OPEN` antes de la 6.ª petición y la 7.ª falla en < 50 ms | `CLOSED` con 1 fallo por petición y ≈ 2,8 s cada una *(observado)* |
| H2 | **a)** MockMvc: el caso de uso lanza `QueryTimeoutException`; GET ⇒ esperar 503 + `Retry-After`. **b)** Extremo a extremo: `docker compose exec postgres psql -c "BEGIN; LOCK TABLE reserva IN ACCESS EXCLUSIVE MODE;"` en otra sesión y `GET /api/v1/reservas/1`. **Ejecutado (X3)** la parte de excepciones | 503 `SERVICIO_NO_DISPONIBLE` a ≈ 1 s | 500 `ERROR_INTERNO` *(excepción medida: `QueryTimeoutException`, ninguna rama la traduce)* |
| H3 | Servidor que no contesta como `jwk-set-uri` y 3 peticiones concurrentes con `kid` desconocido. **Ejecutado (X5)** | Las 3 fallan con 401/503 en ≤ 1,5 s | Ninguna termina en 6 s *(observado)*; con 64 en vuelo, la 65.ª recibe 429 |
| H4 | **a)** Repetir el mismo POST (misma clave y cuerpo). **b)** `Stop-Process` del proceso mientras un POST está bloqueado (con el bloqueo de H2) | **a)** 200/201 con la misma reserva y ETag; **b)** la petición en vuelo termina y luego el proceso sale | **a)** 409 *(ya lo afirma `PostgresPersistenceIT.java:102`)*; **b)** conexión cortada con resultado desconocido |
| H5 | Dos hilos sobre un `CachingAirportCatalog` real: el cargador sin presupuesto, el waiter con 4 s. **Ejecutado (X1)** | El waiter recibe el dato o espera como máximo su propio plazo | El waiter recibe `DEADLINE` y espera 1 617 ms con 1 000 ms de plazo *(observado)* |
| H6 | `OutputCaptureExtension`: forzar la apertura de cada circuito y exigir una línea de log con dependencia, estado anterior/nuevo e instante; consultar `/actuator/metrics` por tasa de fallos, instante del último cambio, 503 por causa y reintentos agotados | Todas existen | No hay log ni métrica; `catalog.client_error` ausente |
| H7 | `docker compose --profile cache pause redis`, 1 POST con 8 ciudades sin caché; leer `reservations.cache.errors` y `reservations.circuit.state{dependency=redis}`. Para la cola: parar Redis 10 min con carga y observar el heap | POST < 1 s extra; circuito abierto tras ≈ 20 operaciones; heap estable | POST ≈ 3,5 s y 503 por plazo; heap creciente *(no ejecutado)* |
| H8 | Borrar un enlace por la API de gestión de RabbitMQ (`:15672`), publicar 5 eventos de ese tipo y 1 de otro | El circuito sigue `CLOSED`; el sano se entrega; los no enrutables van a cuarentena con alerta | Circuito `OPEN` 30 s; el sano espera *(no ejecutado; derivado del código)* |
| H9 | IT con un `NotificationInbox` que lanza siempre para el mensaje A; publicar A y luego B y avanzar el reloj | B se procesa y A queda en cuarentena tras N intentos | B no se procesa nunca |
| H10 | **a)** 64 GET concurrentes con la base sana. **b)** `docker compose restart postgres` con 20 peticiones/s; medir tiempo hasta 0 errores | 0 errores en a); recuperación < 5 s y sólo 503 | Errores 500 en a) o en b) *(no ejecutado)* |
| H11 | Test unitario: dos instancias con el mismo fallo calculan el instante del siguiente intento | Los instantes difieren | Idénticos |
| H12 | `docker compose --profile messaging pause rabbitmq` y medir el retraso del `NotificationWorker` | Retraso < 5 s | Retraso ≈ duración del lote bloqueado |
| H13 | Un cliente que envía 1 byte cada 5 s en 64 conexiones; luego una petición normal | La normal responde | 429 |

## 3. Presupuesto de latencia con valores reales

### 3.1 Valores reales que intervienen

| Parámetro | Valor | Origen |
| --- | --- | --- |
| Plazo POST / PUT / DELETE / GET | 4,0 s / 4,5 s / 2,0 s / 3,0 s | `ResilienceProperties.java:14` |
| Reserva de escritura / paso mínimo | 1,25 s / 0,3 s | `RequestBudget.java:18,20` |
| Espera por conexión Hikari | 0,25 s (pool de 10) | `application.properties:16,18` |
| Tope de sentencia / de transacción | 1 s / 1 s | `application.properties:19,20`; `ReservationPersistenceAdapter.java:35,38` |
| Catálogo | connect 0,5 s, lectura 2 s, 3 intentos, espera ≈ 100 y ≈ 200 ms ±50 % | `AirportProviderProperties`, `ResilienceProperties.java:24` |
| Redis | 250 ms por comando y por conexión | `AirportRedisConfiguration.java:19,21` |
| Broker | conexión 3 s, confirmación 5 s | `application.properties:58,59` |

### 3.2 `POST /api/v1/reservas` con ida y vuelta y escala (8 ciudades en serie)

| Tramo | Llamadas | Peor caso apilado, sin plazo | Con el plazo implementado | Medido |
| --- | --- | --- | --- | --- |
| Descarga JWKS | 0–1 | **sin límite** | no acotada | bloqueada ≥ 6 s (X5) |
| Lectura del cuerpo | 1 | hasta el timeout de Tomcat (no configurado) | no acotada | — |
| S1 · lecturas previas (identidad, permisos, usuario, itinerario, pasajeros) | 5 | 5 × (0,25 + 1,0) = **6,25 s** | cada una sólo empieza con ≥ 0,3 s de plazo | lectura bloqueada aborta en **1,046 s** |
| Redis (3 operaciones × 8 ciudades) | 24 | 24 × 0,25 = **6,0 s** | **fuera del plazo**; sólo el reloj general lo limita | — |
| S2 · catálogo | ≤ 8 × 3 | 8 × (3 × 2,5 + 0,3) = **62,4 s** | ≤ `min(2 s, restante − 1,25 s)` por intento | catálogo colgado: **≈ 2,76 s** y 503 en la 1.ª ciudad (X2) |
| S3 · escritura | 1 | 0,25 + 1,0 = **1,25 s** | empieza sólo con ≥ 0,3 s | escritura bloqueada aborta en **1,111 s** |
| **Total** | | **≈ 76 s + JWKS ∞** | **≈ 4,95 s** (4,0 + 1,25 − 0,3) + JWKS y cuerpo sin acotar | |

Con Redis colgado y el resto sano, cada ciudad sin caché cuesta ≈ 1,0 s (H7): el POST agota el plazo en la 4.ª.

### 3.3 Techo por camino

| Camino | Plazo | Peor caso con el diseño (plazo + 1,25 s − 0,3 s) | Llamadas a la base | Notas |
| --- | --- | --- | --- | --- |
| `POST` | 4,0 s | **≈ 4,95 s** | 6 | Más JWKS y cuerpo sin acotar |
| `PUT` | 4,5 s | **≈ 5,45 s** | **9** (la misma reserva se lee 3 veces: documentado en `docs/16` §11) | Hace además las 24 operaciones Redis y las consultas al catálogo |
| `DELETE` | 2,0 s | ≈ 2,95 s | 4 | Sin catálogo ni Redis |
| `GET` (una reserva) | 3,0 s | ≈ 3,95 s | 2 (identidad + lectura) | |
| `GET` (listado) | 3,0 s | ≈ 3,95 s | 2 | Transacción `REPEATABLE_READ` con tope de 1 s |

**Comparación con el cliente.** El repositorio no contiene frontend ni declara un timeout de cliente (ni el OpenAPI ni la documentación), así que no puedo medir lo que espera. Como referencia no verificada: los SDK móviles suelen fijar 10–60 s, `fetch` del navegador no tiene límite, y los balanceadores corrientes 30–60 s. Un techo de ≈ 5 s cabe en 10 s, pero **un reintento del cliente tras `Retry-After: 5` ya lo supera**, y H3 no tiene techo alguno.

### 3.4 Pedidos reales que genera un pedido del usuario

| Pedido | Base de datos | Redis | Catálogo (HTTP) | Broker / consumidor (asíncrono) |
| --- | --- | --- | --- | --- |
| `POST` | 6 conexiones | ≤ 24 comandos | **≤ 24** hasta que el circuito abre (con catálogo colgado: 1–2) | ≤ 5 publicaciones + 1 copia a la DLQ; inbox 1; hasta 5 entregas |
| `PUT` | 9 | ≤ 24 | ≤ 24 | igual |
| `GET` | 2 | 0 | 0 | 0 |

Sin anidamiento de reintentos: el cliente HTTP no reintenta por su cuenta (`disableAutomaticRetries`, `AirportProviderConfiguration.java`), el único reintento del catálogo es el de `RetryingCityLookupClient`, y el reintento del consumidor está en otra capa y sobre otro dato. El multiplicador real es el **cliente del usuario** con `Retry-After`.

## 4. Mitigación propuesta por hallazgo

| # | Mitigación (sin código) |
| --- | --- |
| H1 | Registrar en el circuito el primer intento con su duración real aunque el reintento se recorte, y reducir el mínimo de llamadas (5–10) o pasar a una ventana por conteo; etiquetar el fallback de un catálogo colgado como `error`/`timeout`, no `deadline`. |
| H2 | Traducir en un único punto las excepciones de acceso a datos y de transacción (timeout, pool agotado, conexión) a la excepción de dominio que ya produce 503 + `Retry-After`, y distinguir "saturado" de "caído" en el log. |
| H3 | Construir el decodificador con un cliente de claves con timeouts explícitos (conexión 500 ms, lectura 1 s) y una caché que siga sirviendo las claves vencidas mientras falle el refresco; dar al JWKS métrica y alerta propias. |
| H4 | Que repetir la misma clave y el mismo cuerpo devuelva la reserva original con su ETag (409 sólo si el cuerpo difiere); activar `server.shutdown=graceful` con un plazo mayor que el techo de petición; documentar la regla "reintentar siempre con la misma clave". |
| H5 | Que cada waiter espere con su propio plazo restante y que un `DEADLINE` del cargador no se propague: el waiter debe reintentar la carga con su presupuesto. |
| H6 | Registrar cada transición con instante y motivo; publicar tasa de fallos/lentas e instante del último cambio; contar los 503 por causa y los reintentos agotados; registrar (con límite de frecuencia) los fallos del planificador y del consumidor; implementar `catalog.client_error`; exportar las métricas a un registro consultable (Prometheus es gratuito) con las alertas del §3 del doc 16. |
| H7 | Dar a la caché un presupuesto total por petición (≈ 300 ms) o hacerla consciente del plazo; eliminar el segundo `get` del camino del miss; configurar Lettuce para rechazar comandos con la conexión caída y acotar su cola; bajar el mínimo de llamadas del circuito de Redis. |
| H8 | Clasificar `UNROUTABLE` como fallo de configuración: no cuenta para el circuito, no cierra la conexión, aparta el mensaje con alerta propia. |
| H9 | Contador de intentos por mensaje en el consumidor y cuarentena tras N; añadir jitter, log y métrica por fallo. |
| H10 | Medir la adquisición y la creación de conexión con TLS real; separar el tiempo de creación del de espera o subir el valor tras medir; dimensionar el pool respecto de las 64 concurrentes. |
| H11 | Añadir jitter a la pausa y al backoff del consumidor. |
| H12 | Separar las tareas en planificadores distintos o limitar la duración del lote por tiempo. |
| H13 | Leer el cuerpo con un tiempo máximo total y fuera del permiso, o fijar el timeout del conector. |

## 5. Limitaciones asumidas (no son hallazgos)

| Limitación | Dónde está asumida | Por qué no es un hallazgo |
| --- | --- | --- |
| Health indicators de Redis y RabbitMQ apagados | `application.properties:37`; diseño del requerimiento | Decisión explícita: no sacar la instancia de rotación por un componente del que no depende para responder |
| Límite de peticiones local por instancia | README, ADR 0012 | Documentado; no hay almacén compartido gratuito en este alcance |
| Dato viejo del catálogo por instancia, sólo positivos, 2 h | ADR 0010 (enmienda) | Evaluado: el itinerario sale de la base propia y el dato viejo sólo afecta a la existencia del aeropuerto; la respuesta lo declara con `X-Degraded` y métrica. El riesgo (un aeropuerto dado de baja hace < 2 h) es bajo |
| Validación de las 8 ciudades en serie | `docs/16` §6 y §10 | Reconocida como "debilidad estructural"; la mejora exige conocer el API real |
| Techo de ≈ 5 s y no 4,5 s | `docs/16` §11 | Documentado con su causa (granularidad de Spring/Hibernate) |
| Métricas `deadline.exceeded` y `outbox.released` no implementadas | `docs/16` §11 | Documentado. *(Lo que falta **sin** estar documentado está en H6)* |
| Lecturas triplicadas del PUT | `docs/16` §11 | Documentado como pendiente |
| `Retry-After` y `X-Degraded` fuera del OpenAPI | `docs/16` §11 | Documentado como pendiente |
| 200 con cuerpo vacío = "no existe" | Etapa 08 (requisito explícito) | Es el comportamiento pedido. Su riesgo (un proxy que devuelve 200 vacío en una avería se cachea como negativo 30 s) queda como nota |
| La idempotencia devuelve 409 | OpenAPI, ADR 0012 | Es contrato documentado; **lo que sí es hallazgo es su combinación con `Retry-After` y la falta de apagado ordenado (H4)** |
| Crecimiento de `reservation_outbox` | `scripts/messaging-retention.sql` | Hay una política de retención operativa |
| Un catálogo que acepta la conexión y no contesta | Diseño (bulkhead de 8, lectura de 2 s) | El daño sobre hilos y pool está acotado: ≤ 8 hilos × 2 s y ninguna conexión de base retenida. Lo que no está acotado es el circuito (H1) |

## 6. Orden sugerido de remediación

**Criterio:** (1) lo que puede dejar sin servicio a toda la API o perder dinero; (2) alcance × probabilidad; (3) lo que **habilita medir** antes de lo que hay que calibrar; (4) el coste, sólo para desempatar.

| Ola | # | Motivo |
| --- | --- | --- |
| 1 · Riesgo de caída total o de pérdida de negocio | **H3**, **H4**, **H1**, **H2** | H3 puede tumbar toda la API con un IdP lento y sin tocar la base. H4 duplica o pierde reservas. H1 deja el camino del POST pagando 2,8 s por petición durante toda una caída del catálogo. H2 convierte cualquier incidente de PostgreSQL en 500 |
| 2 · Habilitar y robustecer | **H6**, **H5**, **H7** | H6 va antes de calibrar nada más: sin transiciones ni causas no se pueden ajustar H1, H7 ni H10 con datos. H5 y H7 son fallos correlacionados que aparecen justo en un incidente |
| 3 · Latentes con probabilidad baja hoy | **H10**, **H8**, **H9** | Dependen de un cambio de topología, de TLS en producción o de un defecto futuro |
| 4 · Higiene | **H11**, **H12**, **H13** | Efecto acotado o fuera de la ruta del usuario |

## 7. Lo que se revisó y está bien

| Comprobación | Resultado | Evidencia |
| --- | --- | --- |
| Reintentos implícitos del cliente HTTP | **No existen** | `disableAutomaticRetries()` en `AirportProviderConfiguration`; prueba que cuenta 5 llamadas exactas |
| Una escritura reintentada sin clave de idempotencia | **Ninguna en el servidor**. El único reintento de escritura es el del cliente (H4) | El `GET` del catálogo es el único reintento en proceso |
| Un catálogo colgado ¿agota el pool de la base? | **No**: las llamadas al catálogo ocurren fuera de transacción y el caso de uso no es transaccional | `ReservationService` sin anotaciones; `BoundedRemoteAirportCatalog.java:13` limita a 8 hilos |
| ¿Abortan de verdad las sentencias a 1 s? | **Sí** | **MEDIDO (X3)**: 1 046 ms (lectura) y 1 111 ms (escritura) contra bloqueos de 5 s |
| Duplicados del relay del outbox | Seguros: el consumidor deduplica por `messageId` | `JdbcNotificationInbox.java:20` (`ON CONFLICT DO NOTHING`) |
| Reclamos del outbox entre instancias | Seguros: `FOR UPDATE SKIP LOCKED` y fencing con `claim_token` | `JdbcDispatchStore`; `PostgresPersistenceIT` (`concurrentDispatchersClaimOnlyOnce`, `releasedMessageDoesNotConsumeAnAttempt…`) |
| Arrendamiento (30 s) frente al peor tiempo de publicación (3 + 5 s) | Holgado | `OutboxDispatcherService.java:13`; `application.properties:58,59` |
| Progresión del backoff del outbox | Acotada: 30 s ×2ⁿ⁻¹, techo 30 min, ±20 % | `RetryPolicy.java:8-9` |
| Backoff del catálogo | Exponencial con jitter ±50 %, 3 intentos | `FailurePolicies.retry` |
| Una caída del broker ¿mata mensajes? | **No** desde la etapa 16: se liberan sin gastar intento | `OutboxDispatcherUnavailableTest`; IT `aBrokerOutageNeverKillsMessages…` |
| Un circuito abierto ¿es permanente? | **No**: transición automática a semiabierto | `FailurePolicies.java:60`; `ResilienceConfigurationTest`; `CatalogResilienceChainTest` |

## 8. Experimentos ejecutados (eliminados tras ejecutarse)

Entorno: Windows 11, JDK 21, Docker Desktop; PostgreSQL 18 del `compose.yaml`. Resultados literales:

```
X2  (catálogo que acepta y no contesta; plazo de 4 s; lectura configurada 2 s)
    petición 1: ExternalCatalogException(DEADLINE) en 2766 ms | circuito=CLOSED fallos=1 lentas=1 llamadas=1
    petición 2: ExternalCatalogException(DEADLINE) en 2759 ms | circuito=CLOSED fallos=2 lentas=2 llamadas=2
    petición 3: ExternalCatalogException(DEADLINE) en 2760 ms | circuito=CLOSED fallos=3 lentas=3 llamadas=3
    petición 4: ExternalCatalogException(DEADLINE) en 2788 ms | circuito=CLOSED fallos=4 lentas=4 llamadas=4

X1a cargador: ExternalCatalogException(DEADLINE)
X1a waiter con presupuesto sano de 4 s: ExternalCatalogException(DEADLINE)
X1b waiter con plazo de 1000 ms esperó 1617 ms; plazo restante al volver: 0 ms

X3  (otra transacción bloquea 5 s; con los topes de 1 s de la etapa 16)
    lectura  : QueryTimeoutException en 1046 ms      (bloqueo de tabla)
    escritura: PersistenceException   en 1111 ms      (bloqueo de fila)

X5  (servidor de claves que acepta y no contesta; 3 peticiones concurrentes, caché de claves vacía)
    terminaron=0 tras 6002 ms; peticiones al JWKS=1
```

Estado final: `mvnw clean test` sobre el repositorio restaurado; el archivo `PostgresPersistenceIT.java` recuperó su hash original y no queda ningún archivo de experimento.

## 9. Remediación — ola 1 (H3, H4, H1, H2)

Aplicada el 2026-11-07. Cada fila dice qué cambió, cómo se verificó y qué queda sin cubrir. El resto de los hallazgos (H5–H13) **no se tocó**; siguen abiertos en el orden del §6.

| # | Estado | Qué se cambió | Verificación | Residual / decisiones |
| --- | --- | --- | --- | --- |
| H3 | **Corregido** | `JwksDecoders` sustituye al constructor por defecto: descarga con conexión 500 ms / lectura 1 s / 50 KiB; espera por descarga ajena 2 s; caché de claves 5 min **tolerante a caídas** (sirve claves vencidas hasta 1 h); refrescos limitados a 1 cada 30 s. Un `AuthenticationServiceException` (emisor no verificable) responde **503 + `Retry-After: 5`** y deja un log con sólo el tipo; un token inválido sigue siendo 401 | `JwksDecodersTest` (emisor sano; colgado con caché vacía: 3 peticiones concurrentes terminan en < 3,5 s en lugar de bloquearse; caída tras calentar la caché; recuperación; configuración inválida) y `JwksOutageHttpTest` (cadena de seguridad real: 503 / 401 / 401) | **Cambio de comportamiento:** un `kid` desconocido durante el intervalo de refresco limitado (30 s) ahora produce 503, no 401. Es lo correcto (el token puede ser válido) pero conviene saberlo. Probado con un emisor simulado, no con un IdP real. Sigue sin haber métrica propia del JWKS (sólo el log y el contador de 503) |
| H4 | **Corregido** | Repetir la misma solicitud con la misma `Idempotency-Key` **devuelve la reserva original** (misma respuesta, mismo ETag, sin catálogo, sin escritura y sin evento nuevo); con una solicitud distinta, 409. También cubre la carrera entre dos solicitudes idénticas simultáneas. Nuevo puerto `ReservationStore.findByIdempotencyKey`. `server.shutdown=graceful` con 15 s. Contrato OpenAPI 1.4.0 | `ReservationServiceTest` (4 casos nuevos), `PostgresPersistenceIT` (reproducción por HTTP: mismo `Location` y ETag, 1 reserva, 1 evento, 1 auditoría; carrera: ambas reciben la misma reserva) y `ApplicationPropertiesTest` | La reproducción devuelve el **estado actual** de la reserva, no una copia de la primera respuesta: si la reserva se modificó con un PUT, repetir el POST original da 409; si se canceló, devuelve la cancelada con el mismo cuerpo. No hay cabecera `Idempotent-Replayed`. El apagado ordenado se verificó por la propiedad, **no** con un cierre real del proceso. Cada POST hace una consulta más a la base (7 en lugar de 6) |
| H1 | **Corregido** | El circuito del catálogo pasa a ventana **por conteo** (10 llamadas, mínimo 5): se abre tras 5 fallos aunque el tráfico sea bajo. Los reintentos conservan la **causa real** (`TRANSPORT`) en lugar de informar `DEADLINE`, de modo que el fallback y el contador digan `error` y no `deadline` | `CatalogResilienceChainTest` (catálogo que no contesta: 1 intento real por petición, circuito `OPEN` a la 5.ª, la 6.ª falla en < 100 ms sin llamar; la causa es `TRANSPORT`) y `ResilienceConfigurationTest` | El umbral de 5 es una decisión sin medir: con un catálogo sano que falla de forma aislada cada tanto, 5 fallos entre las últimas 10 llamadas son improbables (< 0,01 % con un 5 % de errores aleatorios), pero conviene revisarlo con datos reales (§9 del doc 16) |
| H2 | **Corregido** | Los fallos de acceso a datos de disponibilidad (`TransientDataAccessException`, `DataAccessResourceFailureException`, `TransactionException`) se traducen a **503 `SERVICIO_NO_DISPONIBLE` + `Retry-After: 5`**, con log del tipo (sin mensaje, que puede traer SQL) y contador `reservations.persistence.unavailable{type}`. Un defecto real (SQL inválido, integridad) sigue siendo 500. **Corrección adicional:** el 503 del catálogo ya no invita a reintentar los errores permanentes (credencial vencida, contrato roto), que ahora dejan un log y el contador `reservations.catalog.client_error` prometido en el doc 16 §4.1 | `ReservationControllerTest` (6 tipos de disponibilidad ⇒ 503; 2 defectos ⇒ 500; sin fuga de SQL), `ReservationExceptionHandlerTest` (contadores) | Verificado con excepciones sintéticas de los tipos que Spring documenta y con el tipo medido en X3 (`QueryTimeoutException`); el agotamiento real del pool de Hikari no se ejercitó |

**Observación de la verificación (relevante para H4).** Apache HttpClient 5, el cliente HTTP que usa `TestRestTemplate` y muy común en Java, **reintenta por sí solo cualquier 503 con `Retry-After`, también los POST**. La prueba extremo a extremo de H2 lo reveló: el primer GET recibió el 503 esperado y, 5 s después, el cliente repitió la petición y obtuvo 200. Es el comportamiento que `Retry-After` busca, pero convierte la reproducción idempotente de H4 en una condición de seguridad y no en una comodidad: sin ella, esos reintentos automáticos de POST habrían duplicado reservas. Quien consuma la API con otro cliente debe asumir que un 503 puede reintentarse con la misma `Idempotency-Key`.

**Verificación final de la ola 1.** `docker-dev.ps1 Test` con PostgreSQL, Redis y RabbitMQ reales: **237 pruebas unitarias y 45 de integración, 0 fallos, BUILD SUCCESS**. Pendientes: H5–H13 (ver §6), el cierre real del proceso para comprobar el apagado ordenado, y la prueba contra un emisor JWT real.

## 10. Remediación — ola 2 (H6, H5, H7) y H11

Aplicada el 2026-11-07. Los hallazgos H8, H9, H10, H12 y H13 siguen abiertos (ver `docs/18-implementacion-resiliencia.md` §5).

| # | Estado | Qué se cambió | Verificación | Residual |
| --- | --- | --- | --- | --- |
| H6 | **Corregido** | Cada transición de circuito deja log (WARN al abrirse, INFO al recuperarse) y contador; se publican el instante de la última transición y las tasas de fallos y lentas; reintentos con intentos / agotados / curados; contadores de plazo agotado, de 503 por causa y de `catalog.client_error`; el consumidor y el planificador ya no tragan los fallos (contador + aviso con límite de frecuencia); exportación a Prometheus; 11 reglas de alerta | `ResilienceConfigurationTest`, `ThrottledLogTest`, `MessagingSchedulerTest`, `RabbitNotificationConsumerFailureTest`, `ReservationExceptionHandlerTest`, `AlertRulesTest`, `ApplicationPropertiesTest`; y el escenario real de `docs/18` §6.3, donde la aplicación registró `ABIERTO (CLOSED -> OPEN)`, `OPEN -> HALF_OPEN` y `HALF_OPEN -> CLOSED` | El archivo de alertas sólo se validó estructuralmente: **no se cargó en un Prometheus real** ni se hizo un scrape con un token. Sin contador propio para el JWKS |
| H5 | **Corregido** | Un waiter espera como máximo lo que le queda a *su* petición; si el cargador agotó el suyo (`DEADLINE`) el waiter toma el relevo (hasta 2 veces); los fallos del origen siguen compartiéndose | `CachingAirportCatalogCoalescingTest` (6 casos, incluidos los dos escenarios medidos en X1) | El relevo máximo (2) es una decisión sin medir |
| H7 | **Corregido** | Tope de 300 ms por petición para toda la espera a Redis; Lettuce rechaza comandos con la conexión caída y la cola se acota a 256; circuito de Redis por conteo (10, mín. 5) | `RequestBudgetTest`, `CircuitBreakingAirportExistenceCacheTest`, `AirportCacheConfigurationTest` | Verificado por configuración y con dobles; **no se pausó un Redis real bajo carga**. La acumulación de comandos en la cola de Lettuce (hallazgo inferido) queda eliminada por configuración, no medida |
| H11 | **Corregido** | La pausa tras un broker caído y la espera del consumidor llevan jitter ±20 % y techo (60 s en el consumidor) | `OutboxDispatcherUnavailableTest`, `RabbitNotificationConsumerFailureTest` | — |

## 11. Remediación — ola 3 (H8, H9, H10)

Aplicada el 2026-11-07. Siguen abiertos H12 y H13 (ver `docs/18-implementacion-resiliencia.md` §5).

| # | Estado | Qué se cambió | Verificación | Residual |
| --- | --- | --- | --- | --- |
| H8 | **Corregido** | Un evento que ninguna cola recibe es `PERMANENT`: pasa a la DLQ sin gastar los 5 intentos, **no cuenta** contra el circuito y no cierra la conexión (que está sana). Se redeclara la topología para que los mensajes siguientes recuperen un enlace borrado. Contador `reservations.messaging.unroutable` y aviso con límite de frecuencia (sólo la clave de enrutamiento, nunca datos de la reserva) | `RabbitMessagingIT` contra un RabbitMQ real: se borra el enlace y se comprueba que el mensaje no enrutable va a la DLQ, que el circuito sigue cerrado, que no se gastan intentos y que el siguiente mensaje sano se entrega | La redeclaración de la topología es la reparación de un enlace borrado; si el broker rechaza la redeclaración se cierra la conexión y el siguiente ciclo reconecta |
| H9 | **Corregido** | El consumidor cuenta los fallos seguidos **del mismo mensaje** (por su contenido). Tras 5 que no se deban a una caída de la base ni del canal, publica el mensaje en la DLQ, lo confirma y sigue. Una caída de la base **nunca** aparta nada. Contador `reservations.messaging.consumer.poisoned` | `RabbitNotificationConsumerFailureTest`; `RabbitMessagingIT`: un mensaje que siempre falla se aísla a la DLQ y la cola sigue avanzando, y una caída de la base, por larga que sea, no aísla nada | "Es de infraestructura" se decide por el tipo de excepción (`DataAccessFailures`, `AlreadyClosedException`, `ShutdownSignalException`); una excepción de infraestructura nueva y no tipada contaría contra el mensaje |
| H10 | **Corregido con medición, en un entorno degradado** | Pool de 10 → **20** y espera por conexión 250 → **1000 ms** (ambos sobrescribibles: `DB_POOL_SIZE`, `DB_CONNECTION_TIMEOUT_MS`). Un 500 que la medición reveló —`org.hibernate.TransactionException: transaction timeout expired`, otra clase que la de Spring— ahora se traduce a 503. Una excepción cuya causa real es de disponibilidad (`JpaSystemException` con SQLSTATE `08`, `57P0x`, `53300`, EOF) también | Medición: ver abajo. `DataAccessFailuresTest`, `ReservationControllerTest`, `ApplicationPropertiesTest` y `PostgresPersistenceIT` (ráfaga de 64: ningún 500, mayoría 200) | **No se midió con TLS real** (`verify-full`) ni la creación de una conexión TLS; el tamaño del pool y la espera se eligieron en una máquina con 2,4 GB libres, donde la mediana subió a 1–4 s. En producción hay que repetir la medición con `hikaricp.connections.acquire` |

**Lo medido en H10** (64 `GET` concurrentes contra PostgreSQL real, base sana, 3 ráfagas por configuración; respuestas 503 por ráfaga):

| Pool | Espera | 503 en las 3 ráfagas | Otros |
| --- | --- | --- | --- |
| 10 | 250 ms (antes) | 24 / 42 / 46 | — |
| 20 | 250 ms | 6 / 26 / 19 | 1 × 500 |
| 10 | 1000 ms | 2 / 6 / 11 | — |
| 20 | 500 ms | 0 / 27 / 2 | 1 × 500 (`org.hibernate.TransactionException`, "transaction timeout expired") |
| 20 | 1000 ms (**elegido**) | 0 / 0 / 0 | — |

La espera de 1000 ms con pool 20 fue la única configuración sin una sola respuesta de error en tres ráfagas. Es una muestra pequeña en un equipo cargado: demuestra que 250 ms con pool 10 **sí** rechazaba ráfagas legítimas con la base sana, no que 20/1000 sea el óptimo.

**Reinicio de PostgreSQL bajo carga continua** (4 clientes, `docker restart`): el primer fallo llegó ≈ 0,7 s después de pedir el reinicio; todos fueron 503 salvo una respuesta 500 (un `JpaSystemException` con la conexión cortada a mitad de consulta, ahora traducida a 503); la latencia máxima fue 554 ms (falla rápido) y las respuestas 200 se reanudaron ≈ 3,1 s después de que la base volvió, sin intervención.

**Efecto sobre el presupuesto.** `RequestBudget.WRITE_RESERVE` sigue en 1,25 s (250 ms de adquisición + 1 s de transacción) y los plazos por método no cambian. Con 1000 ms de espera, un paso de escritura que se encuentre el pool saturado puede tardar hasta 2 s (1 s esperando + 1 s de transacción), es decir **hasta 750 ms por encima de su reserva**: el plazo ya no es un techo duro bajo saturación del pool, sino que se verifica antes de empezar cada paso (`MIN_STEP`). Es una decisión consciente —falla rápido en vez de rechazar ráfagas legítimas— y queda registrada como residual, no como cuadre de presupuesto.

## 12. Remediación — ola 4 (H12, H13)

Aplicada el 2026-11-07. Con esta ola no queda abierto ningún hallazgo de H1–H13; quedan las limitaciones asumidas de `docs/18-implementacion-resiliencia.md` §5.

| # | Estado | Qué se cambió | Verificación | Residual |
| --- | --- | --- | --- | --- |
| H12 | **Corregido** | El ciclo único se partió en tres tareas programadas independientes —`dispatchTick` (despachador del outbox), `consumeTick` (consumidor del buzón) y `workTick` (trabajador de notificaciones)— y `spring.task.scheduling.pool.size=3` les da un hilo a cada una. Cada tarea conserva su retardo fijo, así que no se solapa consigo misma, y mantiene su contador de fallos por etapa | `MessagingSchedulerTest`: cada etapa es una tarea `@Scheduled` y el tamaño del pool es ≥ al número de tareas (si alguien añade una cuarta sin subir el pool, falla); y una prueba con un `ThreadPoolTaskScheduler` real donde un despachador **bloqueado** no impide que el trabajador corra | La concurrencia entre tareas se apoya en que despachador, consumidor y trabajador ya eran seguros con varias instancias (reclaman con arrendamiento); `RabbitNotificationConsumer.poll` es `synchronized`. No se probó con dos instancias de la aplicación a la vez |
| H13 | **Corregido** | El cuerpo se lee **antes** de tomar el permiso de concurrencia y con un tiempo **total** máximo de 5 s (`RequestSafetyFilter.BODY_READ_LIMIT`); si se agota, 408 y se cierra la conexión. Además el conector de Tomcat tiene `server.tomcat.connection-timeout=3s` (antes 20 s por defecto) y `keep-alive-timeout=20s` | `RequestSafetyFilterSlowBodyTest`: con **un solo** permiso, un cliente que no termina su cuerpo no impide que un `GET` sano reciba 200; un goteo de un byte cada 50 ms se corta cerca del límite; un cuerpo normal llega intacto; el tope de concurrencia sigue vigente durante el procesamiento. Y `PostgresPersistenceIT` contra un Tomcat real con un socket crudo: un cliente que gotea un byte por segundo recibe **408 a los 5,1 s**, uno que no envía nada se corta a los **3,0 s**, y la API sigue respondiendo 200 mientras tanto | (1) El cliente que no envía nada no recibe el 408 sino un **401**: lo corta el timeout del conector y Tomcat sustituye la respuesta al despachar a `/error` (intenté confirmar la respuesta con `flushBuffer` y no lo evitó). Es cosmético —la conexión se cierra a los 3 s y el hilo se libera— pero el contrato no lo describe. (2) Un cliente lento ya no gasta una plaza de las 64, pero **sí un hilo de Tomcat** (200 por defecto) durante ≤ 5 s: 200 conexiones lentas simultáneas aún pueden agotar los hilos. Eso lo resuelve un proxy inverso con sus propios timeouts, no esta aplicación. (3) Leer el cuerpo antes del permiso significa que un `429` por concurrencia llega tras recibir el cuerpo (≤ 64 KiB). (4) `408` no está declarado en el OpenAPI |
