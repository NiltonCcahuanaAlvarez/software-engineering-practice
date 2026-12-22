# 14 — Revisión de mensajería y fallos de producción

Fecha: 2026-11-04. Alcance: checkout local y `docs/13-topologia-mensajeria.md`. Sólo revisión; no se cambia código productivo, permisos, migraciones, políticas de RabbitMQ ni el diseño auditado.

## Alcance y evidencia disponible

El checkout usa `com.example.reservations`, una outbox PostgreSQL y tres tipos de evento. No contiene las clases InMemoryEventOutbox, OutboxDispatcherService, OutboxDispatchScheduler, LoggingNotificationAdapter ni el DomainEvent sellado descritos en la consigna. `NotificationGateway.java:3` declara expresamente que es una extensión para un worker futuro; `infrastructure/adapter/out/notification/package-info.java:1` declara pendiente su implementación. La etapa 13 es una propuesta, no un sistema de mensajería ya instalado (`docs/13-topologia-mensajeria.md:3` y `:244`).

Se intentó consultar el enlace GitHub de la consigna y su URL raw, pero ambas lecturas fallaron. No se atribuye contenido inspeccionado a ese enlace. El diseño auditado es el documento local entregado en el paso anterior.

**Resultado: cuatro hallazgos, todos de diseño/integración futura.** No hay evidencia de notificaciones duplicadas en producción ni de una DLQ desplegada que esté perdiendo mensajes. Tampoco sería válido imputar al checkout pérdida por un stub en memoria que no existe aquí. Las severidades siguientes expresan el impacto de implementar literalmente la propuesta sin cerrar estas brechas.

## 1. Hallazgos priorizados

Las rutas Java de evidencia son relativas a `src/main/java/com/example/reservations/`. D13 significa `docs/13-topologia-mensajeria.md`; los números son las líneas del documento auditado, que se conserva sin modificar.

| # | Hallazgo | Categoría | Evidencia | Impacto concreto | Severidad |
| --- | --- | --- | --- | --- | --- |
| H1 | El redrive de un fallo de entrega no tiene una transición que reactive el trabajo original: republicar el evento con el mismo ID puede terminar en ACK sin hacer nada | DLQ / idempotencia | D13:38 exige conservar messageId en recuperación; D13:196 hace ACK del duplicado sin crear otro trabajo; D13:202 lleva a DLQ un evento cuyo inbox/trabajo ya existe y falló | Una cancelación no notificada puede seguir sin entregarse después de que operación arregle el proveedor y vacíe la DLQ; se confunde retirar el mensaje con recuperar el efecto | Alta — contradicción del protocolo de recuperación |
| H2 | La coexistencia de esquemas conserva messageId pero el control de integridad considera conflicto cualquier contenido distinto con ese mismo ID | Idempotencia / DLQ | D13:179 exige ID compartido entre v1/v2; D13:196 compara contenido/hash para el mismo source/messageId | Durante una migración válida, la segunda representación puede ir a cuarentena como corrupción. Puede interrumpir la adopción de v2 y llenar DLQ con eventos legítimos | Alta — contradicción de contrato |
| H3 | El relay propuesto dentro de Reservas no podrá reclamar ni marcar filas con la plantilla de permisos productivos actual | Acoplamiento / pérdida de entrega eventual | `scripts/runtime-role-grants.sql:10` concede sólo INSERT sobre reservation_outbox; D13:187 requiere SELECT FOR UPDATE y actualización del claim; D13:189 requiere UPDATE de publicación. La lista de cambios D13:210 no incluye revisar ese rol ni definir una identidad DB separada para el relay | Reservas podrá seguir creando pendientes, pero el relay bajo ese rol fallará por permisos y ningún aviso avanzará. Es bloqueo de despacho, no desaparición de filas. Los tests como propietario no lo detectarían | Alta — brecha de integración antes de activar el relay |
| H4 | El backoff de trabajos de envío no cubre el fallo de persistencia del inbox, anterior a crear el trabajo y hacer ACK | Reintentos / DLQ | D13:60 fija delivery-limit=5; D13:67 guarda backoff en trabajos persistentes; D13:196 exige commit del inbox antes del ACK; D13:202 regula reintentos del proveedor. No define pausa/backoff para indisponibilidad de la BD del consumidor antes de ese commit | Con nack/requeue inmediato o reconexión en bucle, una caída breve de PostgreSQL puede consumir el límite y mandar eventos válidos a DLQ masivamente, elevando CPU y trabajo manual. Es un camino sin política definida, no evidencia de un bucle ya implementado | Media — hueco operativo del diseño |

No se califica como “crítico” un defecto que aún no tiene ruta de ejecución desplegada. H1–H3 son condiciones de bloqueo antes de habilitar mensajería; H4 debe cerrarse en la misma implementación del listener.

## 2. Pruebas concretas de detección

Estas son especificaciones de pruebas, no nombres de clases ya existentes. Se pueden implementar con JUnit/Mockito, PostgreSQL local del Compose y puertos fake, sin servicios pagos. Las pruebas con RabbitMQ real requieren primero su incorporación opcional: hoy Compose no lo contiene. No se presenta una prueba contra un broker ficticio como evidencia de una DLQ configurada.

| Hallazgo | Prueba concreta que lo expone | Resultado correcto | Resultado incorrecto |
| --- | --- | --- | --- |
| H1 | Fijar reloj y recibir evento E; confirmar inbox + trabajo. Simular proveedor idempotente fallando hasta terminal y registrar E en DLQ. Corregir proveedor, ejecutar el redrive operativo conservando E.messageId y consumir dos veces esa recuperación. Verificar estado durable, contador del proveedor y registro de recuperación | Reactiva explícitamente el trabajo elegible una vez, produce un único efecto y termina SENT; un trabajo ya SENT no se repite. DELIVERY_UNKNOWN requiere reconciliación, no reactivación ciega | Se hace ACK de E por inbox existente y el trabajo permanece FAILED; o se cambia el ID y se genera un segundo trabajo/envío |
| H2 | Entregar v1 y v2 del mismo hecho con igual source/messageId, mismo significado y representación distinta; repetir en orden inverso. Añadir control negativo con el mismo ID y una referencia de reserva alterada dentro de la misma versión | Una sola acción, ambas versiones compatibles reconocidas, cero conflictos falsos; la alteración real del control negativo sí se aísla | Segunda versión legítima termina en INBOX_CONFLICT/DLQ, o se desactiva toda comprobación y se acepta también la alteración real |
| H3 | Crear esquema y rol NOLOGIN efímeros en PostgreSQL local; aplicar exactamente `scripts/runtime-role-grants.sql` a ese esquema, incluyendo objetos/secuencia necesarios. Bajo SET LOCAL ROLE ejecutar la consulta de claim y la actualización de publicación. Controlar permisos de auditoría y repetir con el rol que se defina para el relay | La identidad del relay puede leer/reclamar/actualizar sólo lo necesario; no puede UPDATE/DELETE/TRUNCATE de auditoría ni crear objetos. El rol HTTP puede seguir separado | SQLSTATE 42501 en SELECT/UPDATE de outbox con el rol actual; o la solución concede superusuario/permisos excesivos. Las pruebas como propietario pasan y ocultan la incompatibilidad |
| H4 | Inyectar fallo transitorio en el puerto inbox antes del commit durante 60 s con reloj virtual y 20 eventos válidos. Instrumentar ACK/NACK, redeliveries, llamadas y estado de pausa. Recuperar DB; ejecutar un poison message separado. Con broker futuro repetir ante caída real de DB | Cero ACK antes de persistir; pausa/backoff acotado sin agotar por fallo sistémico todos los mensajes; tras recuperación cada evento crea un trabajo. Poison permanente va a DLQ de forma controlada | Requeue cerrado en bucle, mensajes válidos alcanzan delivery-limit y terminan en DLQ antes de recuperar DB, consumo elevado o ACK que pierde trabajo |

Para H3 usar una transacción de prueba con ROLLBACK y nombres aleatorios; crear objetos/roles sólo en el PostgreSQL local de tests. No cambiar permisos de usuarios existentes. La prueba debe usar la plantilla real: copiar grants a mano ocultaría futuras divergencias.

### Qué se ejecutó en esta revisión

- Búsqueda de clases, puertos, migraciones, configuración, tests y permisos reales, con líneas de evidencia.
- Sonda local de contrato H2: tomó el ejemplo JSON de D13, mantuvo source/messageId y cambió schemaVersion a 2; incluso canonicalizando el JSON, el hash del contenido es diferente. Confirma la incompatibilidad textual; no prueba el comportamiento de un consumidor inexistente.
- Sonda local de reglas H1: con inbox ya existente y trabajo FAILED, aplicar literalmente “duplicado -> ACK sin otro trabajo” deja el trabajo FAILED. Es un contraejemplo del diseño, no un test end-to-end del software.
- No se ejecutaron fault injections de broker, envío de correos, cambios de roles ni benchmarks. No se afirma haber corrido nuevamente Maven ni ampliado el conteo histórico de pruebas. No se añadieron tests de una implementación simulada como sustituto de la implementación real.

### Comandos disponibles y límites de verificación

Desde la raíz Maven:

```powershell
# Pruebas actuales unitarias y de arquitectura
.\mvnw.cmd verify
# Pruebas actuales de integración con PostgreSQL y Redis de Docker Desktop
.\scripts\docker-dev.ps1 Test -MavenRepository .tools/repository
```

El segundo comando ejecuta `-Pintegration verify` y configura las variables de los servicios locales. `mvn verify` sin ese perfil no ejecuta los IT de PostgreSQL. Después de incorporar las pruebas descritas, las puras deben correr en el primer comando y las de DB en el segundo. Hoy ninguno de esos comandos acredita entrega RabbitMQ ni envío real: el broker y el consumidor todavía no existen.

## 3. Mitigación propuesta por hallazgo

| Hallazgo | Mitigación, sin código |
| --- | --- |
| H1 | Separar “reentregar evento” de “reactivar trabajo fallido”. Definir una operación administrativa durable, autorizada y auditada que cambie el trabajo original si es recuperable; mantener la identidad del hecho y no reactivar SENT ni DELIVERY_UNKNOWN sin reconciliación |
| H2 | Definir identidad lógica común y verificación de integridad por representación/versión, con normalización semántica explícita para versiones compatibles. Mantener detección de colisiones reales sin comparar indiscriminadamente el JSON completo entre v1/v2 |
| H3 | Definir si el relay tiene usuario DB dedicado o comparte proceso con datasource separado; conceder SELECT/UPDATE mínimos sobre outbox y probar esa identidad real. Mantener la auditoría append-only y el rol HTTP con privilegios reducidos |
| H4 | Separar indisponibilidad sistémica del inbox de un mensaje inválido: pausar o desacelerar consumo antes de quemar redeliveries. Definir ACK/NACK, clasificación de errores y métricas para esta fase, además del backoff del proveedor |

## 4. Cobertura de las siete áreas y limitaciones asumidas

| Área | Qué se pudo concluir con evidencia |
| --- | --- |
| Idempotencia | No hay consumidor real al que atribuir doble efecto. UNIQUE(id) y UNIQUE(reserva_id,reserva_version) en outbox no prueban idempotencia de envíos. D13 propone inbox/trabajo idempotente; H1/H2 muestran contradicciones en sus bordes. El riesgo de envío no idempotente ambiguo ya está expresamente limitado en D13:202 |
| DLQ | Hoy no existe DLQ real ni estado FAILED en OutboxJpa; sólo published_at (`infrastructure/adapter/out/persistence/OutboxJpa.java:16`). La futura DLQ y el estacionamiento DB son distintos y están documentados. H1 afecta la recuperación diseñada; no se inventa un estado terminal actual |
| Reintentos | No hay dispatcher actual que haga retries en caliente. D13:190 limita intentos de publicación y D13:202 los de envío idempotente. H4 cubre la fase anterior al inbox que no tiene política. El catálogo conserva su decisión histórica de no configurar timeouts/reintentos; no atribuirle los de otra rama |
| Acoplamiento | `ReservationStore.java:9` prohíbe llamadas al notificador; `ReservationPersistenceAdapter.java:39` ejecuta una transacción DB y no invoca NotificationGateway. No se encontró espera síncrona de Notificaciones en el request. El catálogo sí condiciona create/modify por diseño (`ReservationService.java:64`), no de forma encubierta |
| Pérdida | Reserva/outbox/auditoría se escriben en la misma transacción (`ReservationPersistenceAdapter.java:41`, `:81`, `:83`). Existen pruebas de rollback, no un enqueue en memoria. La ventana confirm-before-markPublished admite duplicación y está reconocida en D13:189. No hay ACK de consumidor implementado para auditar todavía |
| Orden/concurrencia | D13:187 incluye claim/lease; D13:198 asume desorden y supresión de avisos intermedios obsoletos. Que modified llegue antes de created no es un fallo bajo esa política. No se promete entrega ordenada de todos los avisos ni exactly-once |
| Observabilidad | No hay gauges actuales de pendientes/fallidos/antigüedad; exponer Actuator (`application.properties:31`) no crea métricas de outbox. D13:63 y :192 los propone, pero no están implementados. Es una capacidad pendiente declarada del pipeline futuro y debe ser gate de activación, no un supuesto monitor ya operativo |

Limitaciones deliberadas, separadas de los hallazgos:

1. **Sin broker, dispatcher ni consumidor reales.** Declarado en D13:3/:244 y package-info de notification. Hoy se conserva intención de entrega, no se ofrece entrega efectiva de avisos. La función no debe presentarse como lista para producción.
2. **Outbox histórica mínima y contratos diferentes.** D13:234 prevé LEGACY_REVIEW porque faltan datos históricos para v1; no inventar itineraryRef/correlationId usando datos actuales. Es un prerrequisito conocido, no un descubrimiento nuevo de esta revisión.
3. **Confirmed no existe todavía.** `ReservationEvent.java:8` sólo define CREATED/MODIFIED/CANCELLED; D13 reserva confirmed. No reportar ausencia de publicación de un hecho que aún no existe como pérdida de mensajes.
4. **Persistencia local sin HA de RabbitMQ.** D13:63 reconoce que un nodo y volumen local no sobreviven a pérdida de disco; no prometer garantía absoluta ante desastre.
5. **Retención y capacidad finitas.** D13:64 reconoce que una caída indefinida puede obligar a rechazar escrituras. El acoplamiento por capacidad compartida de PostgreSQL está admitido; no es una dependencia síncrona encubierta del consumidor.
6. **Última versión conocida.** D13:198/:200 permite suprimir avisos viejos y reconoce que no se puede retirar un envío ya en vuelo; eso no equivale a reconstrucción event-sourced ni a auditoría completa. Su aceptación por negocio debe mantenerse explícita.
7. **Intervención humana tras agotamiento.** D13:190 no promete recuperación automática infinita. FAILED DB no es una DLQ; una DLQ tampoco soluciona sola la causa. La contradicción hallada es la semántica del redrive H1, no el uso de intervención humana en sí.
8. **Sin webhook ni pagos elegidos.** D13:206 explica la decisión. No se atribuyen dobles cobros ni fallos de callbacks inexistentes.

### Verificaciones que deben acompañar la futura activación

| Escenario | Prueba ejecutable local prevista | Criterio de aceptación |
| --- | --- | --- |
| Caída entre commit y envío | Crear reserva en esquema de prueba; detener sólo el proceso de aplicación después del commit, reiniciar relay con el mismo volumen | Evento recuperado; no se pierde la intención; entrega deduplicada |
| Caída tras confirm antes de marcar published | Barrera/fault injection en adaptador publisher; reiniciar relay | Puede haber dos entregas con el mismo messageId, un solo trabajo lógico |
| Doble dispatcher | Dos workers con latch reclaman un lote real en PostgreSQL; expirar lease y repetir | Claim exclusivo durante lease; worker viejo no marca una fila con token nuevo; duplicado tardío deduplicado |
| Desorden | Entregar cancelled v3, modified v1, created v0 al futuro consumidor | Cursor queda en v3; los anteriores no provocan avisos posteriores obsoletos; registrar superseded |
| Broker/DLQ no disponible | Desconectar broker; luego llenar o deshabilitar destino DLQ en entorno aislado | API no espera al consumidor; pendientes permanecen; no se purga el origen sin transferencia confirmada |
| Poison real a DLQ | Activar futuras definitions/policies en RabbitMQ local y publicar versión no soportada; consultar la cola vía API de management autenticada | Mensaje original en DLQ, sin bucle de retorno automático ni pérdida por overflow; el mock de publisher no basta |
| Observabilidad | Sembrar pendientes con antigüedad conocida y un fallo; consultar métricas con scope operations:read y sink local de alertas | Conteos y edad coinciden, alarma llega al sink, sin IDs personales como tags. Sin autenticación, métricas permanecen protegidas |
| Indisponibilidad prolongada | Consumidor detenido; carga local acotada; observar latencia API, memoria, backlog y disco | Memoria/concurrencia acotadas, backlog durable visible; rechazos explícitos al agotar capacidad, sin éxito falso ni pérdida silenciosa |

Pruebas existentes que ya protegen la parte persistente: `PostgresPersistenceIT.java:322` rollback de alta por fallo outbox; `:332` rollback de actualización y versión; `:342` escritura obsoleta sin nuevo evento; `:366` alta concurrente con ganador único; `:373` actualización concurrente con un evento. No equivalen a pruebas del relay ni del consumidor.

## 5. Orden de remediación

1. **H3 — identidad y permisos del relay:** condición básica para que cualquier publicación avance en un despliegue de mínimo privilegio; evita probar sólo como propietario.
2. **H1 — recuperación de trabajos:** antes de emitir notificaciones reales, asegurar que una intervención no descarte silenciosamente un aviso pendiente ni lo duplique.
3. **H4 — fallo del inbox:** definir la contención de fallos sistémicos al implementar el listener para que una caída normal no llene toda la DLQ de mensajes válidos.
4. **H2 — compatibilidad de representaciones:** cerrar antes de la primera migración/dual publishing; fijar el contrato ahora evita tener que migrar identidades e inbox después.

El orden combina alcance inmediato y dependencia de implementación: H3 bloquea todas las entregas; H1/H4 bloquean recuperación bajo fallos ordinarios; H2 se activa durante una evolución de esquema. Ningún paso debe interpretarse como autorización a habilitar producción sin los gates de entrega, DLQ, observabilidad y protección de datos. La siguiente etapa implementará mitigaciones; esta revisión sólo documenta los problemas y sus pruebas de detección.
