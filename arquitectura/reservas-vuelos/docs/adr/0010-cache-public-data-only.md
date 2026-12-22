# ADR 0010 — Caché de existencia de aeropuertos y lecturas condicionales

Fecha: 2026-11-02. Estado: implementado; **parcialmente reemplazado por [ADR 0016](0016-resilience-per-dependency-circuit-breaker-retry-fallback.md)** (la restricción «sin timeouts ni reintentos» del cliente del catálogo y la copia local con Redis caído; ya enmendado en este documento).

## Contexto y decisión

El repositorio real usa `com.example.reservations` y `/api/v1/reservas`. Mantiene los puertos `AirportCatalog`, `BookingCatalog`, `ReservationStore` y `ReservationQueryPort`; sus firmas no cambian. El proveedor externo de disponibilidad/precios aún no existe. La caché de la etapa 08 era local y remote-first: servía de respaldo, pero no evitaba llamadas exitosas repetidas.

Esta etapa solicita explícitamente que un hit no consulte al origen. Se adopta **cache-first** mediante `CachingAirportCatalog`, decorador del puerto AirportCatalog. Debajo queda `BoundedRemoteAirportCatalog`, que mantiene el límite de llamadas simultáneas. El cliente HTTP conserva sus decisiones: sin timeouts configurados, reintentos ni redirecciones. Las clases remote-first anteriores quedan como referencia compatible, pero no se cablean en producción. Los tests del POST se actualizan para esperar cero consultas remotas en un hit.

Sólo se cachean códigos públicos (máximo 10 caracteres) y booleanos. El almacenamiento tiene una interfaz específica; no admite objetos de dominio, DTOs, nombres, fechas de nacimiento, IDs de usuarios/reservas, itinerarios personales, pagos, tokens ni claves de idempotencia. Las reglas ArchUnit prohíben dependencias de los almacenes hacia modelos de dominio o DTOs REST.

## Trazabilidad y alcance

| Prioridad del análisis | Cuello de botella | Qué se cachea / clave | TTL | Invalidación | Archivos principales |
| --- | --- | --- | --- | --- | --- |
| 1 | API externa de disponibilidad/precios | Diferido: no hay proveedor, puerto ni formato definido | Sin decidir | Revalidación de precio/disponibilidad antes de confirmar, cuando exista | Ninguno; no se inventa la integración |
| 2 | Consultas de ciudades/aeropuertos de POST/PUT | Código → booleano. Namespace `{airports-v1}`, campos por código | Positivo 5 min; negativo 30 s | TTL; invalidate(code) interno; namespace nuevo ante cambio de catálogo | CachingAirportCatalog, AirportExistenceCache, MemoryAirportExistenceCache, RedisAirportExistenceCache, configuraciones AirportCache/Redis |
| 3 | GET individual y maestros de itinerarios | No se cachea el recurso ni maestros en esta etapa; ETag del DTO leído fresco | Ninguno | Cada lectura consulta PostgreSQL | ReservationController, ReservationEtags |
| 4 | GET listado | No se cachean páginas; ETag del resultado fresco | Ninguno | Cada página consulta PostgreSQL y se recalcula | ReservationController, ReservationEtags |
| 5 | POST/PUT/DELETE | No se cachean comandos, respuestas, versión ni idempotencia | Ninguno | No hay entradas de reservas que invalidar | Sin cambios de firmas ni de persistencia |
| 6 | Pagos/notificaciones | No se cachean operaciones con efectos laterales ni outbox | Ninguno | Persistencia transaccional existente | Sin cambios |

Se atiende primero el mayor ahorro implementable: catálogo externo compartido. Disponibilidad/precios permanece pendiente por ausencia de integración, no por preferir un punto menos costoso. Para revisar ese punto se necesitan el contrato real, parámetros que afectan precio, cuotas y tolerancia a obsolescencia.

Los itinerarios compartidos siguen pendientes: hoy `BookingCatalog.findItinerario` se usa para validar escrituras, mientras los GET materializan el grafo JPA a través de ReservationStore/ReservationQueryPort. Decorar BookingCatalog no ahorraría consultas de GET y haría obsoletos datos usados al escribir. Para revisarlo hace falta separar la carga de maestros para lectura, medir su coste/reutilización y definir sus operaciones de actualización e invalidación. No se cachea el grafo completo porque contiene pasajeros. Las páginas añaden alta cardinalidad por usuario/filtros/cursor, baja reutilización y un coste alto de invalidación en memoria limitada.

## TTL y memoria

- 5 minutos positivos conserva el límite de frescura aceptado en la etapa anterior para un catálogo relativamente estable; debe validarse con el proveedor real. No es apropiado automáticamente para inventario o tarifas.
- 30 segundos negativos limita cuánto tarda en reconocerse una ciudad recién incorporada. Un error HTTP/red jamás se convierte en un false cacheado.
- Al vencer, un 200 sin resultados vuelve a producir false y sustituye la entrada positiva vencida. Mientras un positivo está vigente no se consulta la API: es el cambio intencional respecto de remote-first.
- Capacidad por defecto: 1000 códigos. Configurable hasta 10000; no se precargan entidades de la base. El TTL positivo no puede superar una hora y el negativo no puede superar al positivo.
- Presupuesto orientativo de diseño: 256–512 bytes por código contando los dos índices y overhead de Redis, aproximadamente 0.25–0.5 MiB para 1000 entradas, además de la memoria base del servidor. **No es una medición ni una garantía para un free tier concreto.** Medir MEMORY USAGE y memoria total en el proveedor elegido y reducir capacidad si corresponde.
- Memoria local: LRU, expiración al acceder y purga al escribir/medir tamaño; los hits no recorren toda la caché.
- Redis: dos estructuras por namespace, hash de valores `0`/`1` y sorted set de vencimientos. Un script atómico usa TIME del servidor, purga vencidos y expulsa las entradas que vencen antes al superar capacidad. El límite es compartido entre instancias, no multiplicado por servidor de aplicación.
- Las dos claves usan el mismo hash tag. Tienen expiración por inactividad; el TTL lógico por entrada no se renueva al leer. Si Redis expulsa un índice y deja el otro, se descarta el conjunto inconsistente y se consulta al origen. No se sirve un valor sin vencimiento asociado.
- No se ejecuta CONFIG SET en Redis administrado. Si el proveedor admite allkeys-lru/LFU, puede usarlo como límite adicional del servidor. La capacidad de la aplicación sigue vigente aunque no tenga permiso para cambiar políticas. Si Redis rechaza escrituras por falta de memoria, se contabiliza el error y la reserva no falla por la caché.

Referencia sobre límites y expulsión: [Redis key eviction](https://redis.io/docs/latest/develop/reference/eviction/). Los TTL son decisiones de esta aplicación y no promesas del proveedor.

## Invalidación y consistencia

| Operación | Acción |
| --- | --- |
| POST de reserva | No invalida catálogo: no crea ni modifica aeropuertos. La unicidad sigue en PostgreSQL |
| PUT de reserva | No invalida catálogo: cambiar de itinerario no modifica maestros. El nuevo código se carga si falta |
| DELETE de reserva | No usa ni invalida catálogo; cancelación y versión quedan en PostgreSQL |
| Cualquier cambio de reserva | No hay listas ni reservas cacheadas. GET/listado vuelven al origen; no existe invalidación masiva de páginas |
| Cambio del catálogo externo sin aviso | TTL: no se dispone de webhook, versión ni puerto de escritura de maestros |
| Invalidación interna explícita de código | invalidate(code) elimina la entrada. En memoria impide repoblación por cargas anteriores de esa instancia |
| Cambio de proveedor o alcance de credenciales | Cambiar namespace de configuración en todas las instancias; el anterior vence por inactividad |

La invalidación interna es una primitiva comprobada por tests, no un endpoint administrativo expuesto sin seguridad. No se promete consistencia distribuida fuerte frente a futuras escrituras del catálogo: una carga iniciada en otra instancia podría repoblar después de invalidate. Antes de introducir CRUD/webhooks de maestros debe añadirse un token de generación distribuido o versionado del proveedor. Hoy no existen esas escrituras en el sistema; la única obsolescencia aceptada es la del TTL del catálogo público.

Las modificaciones de reservas **siempre leen versión/estado y referencias desde PostgreSQL**, conservan `If-Match` y `@Version`; no consultan una reserva cacheada. La caché de aeropuertos sólo responde existencia y no participa en el cálculo de versión o ETag. Una escritura concurrente legítima aún puede producir 409, pero una caché de reservas no introduce conflictos evitables.

## Disponibilidad y concurrencia

Redis está desactivado por defecto; el backend por defecto es memoria local y la aplicación no crea una conexión Redis automática. Cuando Redis está habilitado, errores de lectura se convierten en miss y errores de escritura no llegan al consumidor: se consulta el origen. No se usa una segunda copia local silenciosa de datos Redis que pueda sobrevivir a una invalidación compartida. Ésta es la distinción entre el fallback de despliegue a memoria (Redis desactivado) y el fail-open en tiempo de ejecución (Redis falla → origen).

Redis tiene presupuesto de conexión/comando de 250 ms por defecto, configurable con propiedades Spring Data. Es independiente del cliente HTTP del catálogo, cuyos timeouts y reintentos no se modifican. No se reintentan operaciones de negocio. Redis no se incluye en la salud global de disponibilidad; los errores de caché se observan mediante métricas.

Las cargas del mismo código se agrupan dentro de cada instancia con un future compartido. No hay lock distribuido: varias instancias pueden cargar un miss simultáneamente. Se mantiene el límite de concurrencia remoto. Sin timeout del catálogo, un origen colgado también puede retener la carga compartida y sus consumidores; no se afirma disponibilidad total bajo esa restricción.

## HTTP y datos sensibles

GET individual y listado aceptan If-None-Match, comparación débil/lista de tags/comodín, y devuelven 304 sin cuerpo si el resultado fresco coincide. El recurso inexistente continúa devolviendo 404. Una actualización cambia el ETag y la siguiente lectura con el tag antiguo devuelve 200 con los datos actuales.

**Todos los endpoints de reservas, errores y respuestas 304 usan Cache-Control: no-store.** No se utiliza public, max-age ni private para autorizar almacenamiento de pasajeros. El ETag es un hash opaco, no datos personales en claro. No se almacenan cuerpos o tags en una caché interna. El 304 reduce payload cuando un cliente envía un validador, pero no ahorra consultas SQL y no autoriza al browser/proxy a retener el cuerpo. La prohibición de almacenamiento prima sobre el beneficio habitual de una caché HTTP.

El contrato OpenAPI generado se actualiza a 1.2.0 con los nuevos headers y 304 sin contenido; conserva paths, DTOs y semántica de escrituras.

## Observabilidad

Actuator expone `reservations.cache.hits`, `misses`, `errors`, `size`, `evictions` e `invalidations` mediante `/actuator/metrics/{nombre}`. Los únicos tags son `cache=airport_existence` y `backend=memory|redis`: no hay códigos, usuarios, pasajeros, URLs o secretos en labels.

Hits/misses cuentan accesos al almacén, incluyendo la comprobación adicional antes de cargar; no equivalen exactamente a peticiones HTTP. Size local es actual; size Redis es el último tamaño global observado en un script y puede quedar desactualizado sin tráfico. Las métricas nunca hacen I/O contra Redis. Evictions incluye vencimientos/expulsiones observados por esta instancia, pero no expulsiones del servidor ni expiración física de todo el namespace entre accesos; para esos eventos consultar métricas del proveedor. Invalidations cuenta invalidaciones ejecutadas sin error, aunque la clave ya no existiera.

## Enmienda — etapa 16 (2026-11-07)

La resiliencia de dependencias (docs/16-resiliencia.md) modifica dos decisiones de este ADR. El resto sigue vigente.

1. **Copia local cuando el circuito de Redis está abierto.** Este ADR rechazaba "una segunda copia local silenciosa de datos Redis". Se admite una copia local por instancia **únicamente mientras el circuito de Redis esté abierto**, con TTL máximo de 1 minuto (`reservations.resilience.redis-breaker.local-ttl`) y capacidad igual a la de la caché. No es silenciosa: cada uso incrementa `reservations.cache.local_fallback` y el estado del circuito se publica en `reservations.circuit.state{dependency=redis}`. Una invalidación explícita limpia siempre la copia local. Motivo: sin ella, un Redis caído enviaría a todas las instancias al catálogo a la vez.
2. **Dato viejo del catálogo (stale-while-error).** Si el origen falla por un motivo técnico (error de red, 5xx, bulkhead saturado, circuito abierto, plazo agotado) y **esta instancia** verificó el código como existente hace menos de 2 h, se responde "existe". Sólo positivos; un "no existe" viejo jamás se sirve. No renueva el TTL normal de la caché. Cada uso incrementa `reservations.catalog.fallback{reason}` y marca la respuesta con `X-Degraded: airport-catalog`. Es un almacén por instancia (no compartido por Redis): tras un reinicio empieza vacío.

El contrato HTTP del catálogo sigue siendo el del repositorio (`GET /cities?airportCode=`; 200 vacío = no existe; 404 = error técnico). Sigue sin servirse dato viejo ante 4xx ni respuestas inválidas.

> Vista arquitectónica de lo que este ADR decide: [docs/28-diagramas-c4.md](../28-diagramas-c4.md) (enlace añadido en la etapa 28; el resto del ADR no cambió).
