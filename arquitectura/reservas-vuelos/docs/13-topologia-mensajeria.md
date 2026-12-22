# 13 — Decisión arquitectónica: topología de mensajería

Fecha: 2026-11-04. Estado: propuesta para implementación. Esta entrega define contratos y topología; no instala un broker, no modifica casos de uso ni declara que las colas ya existan.

## Decisión y alcance

Usar RabbitMQ autohospedado en Docker Compose, opt-in mediante un perfil `messaging`, sin depender de un plan administrado pago. Reservas publica hechos de negocio en un exchange de tipo topic; notificaciones posee su cola durable. PostgreSQL conserva una outbox transaccional y notificaciones conserva un inbox y trabajos durables propios. No se utiliza Redis como broker ni como almacén de deduplicación.

Se elige RabbitMQ porque el alcance necesita entrega de trabajo, aislamiento por consumidor y dead letters, sin requerir un histórico reproducible de eventos como producto. Kafka/streams se reconsiderarían si se exige replay masivo, reconstrucción de proyecciones o múltiples consumidores con offsets independientes durante meses. Una cola directa de órdenes `send-email` acoplaría Reservas a un efecto y destinatario técnico; aquí Reservas sólo publica lo ocurrido. Los consumidores futuros tendrán colas propias, nunca competirán en la cola de notificaciones.

En RabbitMQ un exchange topic enruta a colas; no es por sí mismo un log con retención. [Documentación de exchanges](https://www.rabbitmq.com/docs/exchanges).

### Diferencias verificadas con el repositorio

| La consigna describe | El checkout contiene | Consecuencia |
| --- | --- | --- |
| com.ejemplo.reservations; /v1/reservations | com.example.reservations; /api/v1/reservas | Conservar nombres y contrato reales al implementar |
| DomainEvent sellado y cuatro eventos | domain.model.ReservationEvent con CREATED, MODIFIED, CANCELLED; Reserva tiene ACTIVA/CANCELADA | Se especifica confirmed como contrato futuro, no se publica ni se crea una transición de dominio en esta etapa |
| InMemoryEventOutbox y dispatcher existentes | OutboxJpa y ReservationStore.saveWithEvent: reserva, evento y auditoría en la misma transacción; sin dispatcher | Extender la outbox persistente; no sustituirla por memoria ni asumir que existe un scheduler |
| NotificationPort con adaptador de logging | NotificationGateway es un puerto de extensión sin implementación | Sustituir su responsabilidad de salida por publicación de eventos al implementar; ningún caso de uso llamará al broker |
| PostgreSQL 17, Redis 7, catálogo/MySQL en Compose | PostgreSQL 18 y Redis 7.4 opcional; sin catálogo/MySQL ni broker | Añadir RabbitMQ opcional en una implementación posterior, sin inventar servicios existentes |
| Catálogo con timeout/retry/stale-while-error | Cliente sin timeouts ni reintentos, por restricción anterior; caché cache-first | Mantener comportamiento vigente. Este diseño no habilita reintentos HTTP ni cambia la política del catálogo |

El diseño también indica cómo adaptar las clases nombradas en la consigna si se aplica a esa otra versión. Los eventos del dominio no se alteran por AMQP: un mapper de integración crea un contrato independiente.

## 1. Participantes y comunicaciones

| Origen | Destino | Qué se comunica | Mecanismo elegido | Por qué ése y qué conoce cada parte |
| --- | --- | --- | --- | --- |
| Web/mobile/partner | Reservas | Crear, consultar, modificar, cancelar; confirmar cuando exista ese caso de uso | REST síncrono | El usuario necesita resultado, validación y ETag. El frontend conoce el contrato público y su JWT, no PostgreSQL ni el broker |
| Reservas | PostgreSQL propio | Reserva + auditoría + outbox | Transacción síncrona local | Antes del 2xx deben quedar persistidos el hecho y la intención de publicarlo; el broker no participa en esta transacción |
| Reservas | Redis opcional | Caché de existencia de códigos públicos | Consulta síncrona interna | Es una optimización; caída implica miss/origen. No transporta eventos ni almacena PII |
| Reservas | Catálogo externo | Validación de aeropuertos/ciudades para crear o modificar | REST síncrono detrás de puerto y caché | La respuesta determina si se acepta la operación. El catálogo no conoce reservas ni usuarios. No convertir esta validación en un evento que permita aceptar datos inválidos |
| Relay outbox de Reservas | Exchange reservations.events.v1 | Hechos de reserva ya comprometidos | Evento asíncrono | Sólo conoce exchange, tipo y contrato; no dirección, existencia en ejecución ni API del consumidor. El confirm del broker no espera el envío de notificaciones |
| Exchange | Cola propia de Notificaciones | Copia de los eventos suscritos | Cola durable de suscripción | Guarda trabajo aunque Notificaciones esté caída. Sus instancias compiten sólo entre sí; otro servicio tendría otra cola |
| Consumidor de Notificaciones | Su PostgreSQL/inbox y trabajos | Evento recibido y trabajo de aviso | Transacción local y ACK posterior | La aceptación durable es independiente de enviar un correo. No requiere una transacción distribuida con Reservas |
| Worker de Notificaciones | Directorio/contactos y proveedor de envío | Resolver userId y entregar aviso | Llamada del worker a su puerto de salida | Sólo Notificaciones conoce contactos, plantillas y credenciales. No consulta la BD de Reservas ni reutiliza un JWT de usuario. Si necesita un directorio separado, su contrato y autenticación servicio-a-servicio son propios |
| Operación autorizada | DLQ/estacionamiento persistente | Diagnóstico y redrive controlado | Consumo administrativo | Identidad operativa, auditoría y conservación del messageId. No es un endpoint CRUD de reservas |

No se agregan pagos, inventario de aerolíneas ni analítica como consumidores ficticios. Un precio/disponibilidad que determine la respuesta al usuario seguiría siendo síncrono hasta diseñar explícitamente un flujo de reserva provisional/saga; no basta con añadir una cola.

## 2. Topología propuesta

Los nombres siguientes son contratos de infraestructura propuestos, no recursos ya creados. Todo vive en un vhost separado para este entorno; exchanges durables, colas quorum durables, no exclusivas ni auto-delete y mensajes persistentes.

| Nombre y tipo | Publicador | Consumidores o bindings | Entrega | Orden | Retención propuesta |
| --- | --- | --- | --- | --- | --- |
| reservations.events.v1 — exchange topic | Relay outbox de Reservas | Cola de Notificaciones mediante cuatro bindings explícitos | Publicación con confirms y mandatory; unroutable no se marca publicada | No ofrece orden de negocio | No almacena mensajes |
| notifications.reservations.v1 — cola quorum | Exchange anterior | Instancias del servicio Notificaciones | At-least-once; ACK manual después de commit de inbox + trabajo | Paralelismo y redelivery pueden desordenar; resolver por reservationVersion | Sin TTL de mensajes ni expiración automática de cola; conservar hasta ACK o traslado durable a DLQ |
| notifications.dead.v1 — exchange direct | Dead-lettering de la cola principal; outbox de fallos de Notificaciones | notifications.reservations.v1.dlq con routing key `notifications.reservations.failed.v1` | Transferencia confirmada; estrategia dead-letter at-least-once en cola origen | Ninguna garantía funcional | No almacena mensajes |
| notifications.reservations.v1.dlq — cola quorum | Exchange de dead letters | Operación autorizada; sin consumidor automático de redrive | Custodia durable; ACK sólo después de resolución o archivo durable | No se usa como secuencia | Sin TTL automático; objetivo operativo de resolver/archivar en 30 días, sin borrar silenciosamente |

Bindings del exchange principal: `reservation.created.v1`, `reservation.modified.v1`, `reservation.cancelled.v1` y `reservation.confirmed.v1`. El último se reserva y queda inactivo mientras no exista la transición de confirmación. Routing key = `type + '.v' + schemaVersion`; AMQP message_id = messageId; correlation_id = correlationId; content_type = application/json. El routing key del DLX es el de fallo, pero el JSON conserva el tipo del evento original.

El despliegue aprovisiona durablemente la cola y sus bindings **antes** de habilitar el relay. No exige que el proceso consumidor esté vivo. Si no hay rutas, mandatory produce devolución y la fila sigue pendiente; un confirm por sí solo no prueba que hubiese una cola destino. Las suscripciones son configuración de infraestructura, no código de negocio que conozca consumidores. [Confirms y acknowledgements](https://www.rabbitmq.com/docs/confirms).

### Límites, fallos y recursos

- Propuesta inicial local: máximo 16 KiB por evento, 10 MiB de cuerpos por cola y overflow `reject-publish`; memoria y disco del nodo también deben acotarse/monitorizarse. Son presupuestos iniciales para medir, no una afirmación de capacidad suficiente para la carga productiva. El almacenamiento real incluye índices y overhead.
- Cola principal: delivery-limit explícito de 5 redeliveries como protección ante poison messages. DLX configurado y política `dead-letter-strategy=at-least-once`, `overflow=reject-publish`. La DLQ no tiene otro DLX ni ciclo de retorno automático; su límite de redelivery se desactiva o controla para evitar descarte durante intervención.
- Sin TTL evita que una caída larga borre trabajo. TTL de mensaje expira mensajes: no es un mecanismo de archivo confiable. Se mide antigüedad y se alerta, en vez de hacer que expire una notificación pendiente. [Semántica TTL](https://www.rabbitmq.com/docs/ttl).
- Si la cola o DLQ se llenan, rechazar publicación y conservar el origen pendiente; si el dead-letter target no acepta, la cola origen retiene el mensaje con la política indicada. No usar drop-head. La configuración y sus garantías deben verificarse con la versión exacta elegida. [Quorum y dead-lettering](https://www.rabbitmq.com/docs/quorum-queues).
- Umbrales iniciales: alerta si pendientes superan 1 minuto, alarma si hay DLQ/FAILED o uso de almacenamiento >80%. Revisar 10 MiB según tasa × tamaño × ventana de indisponibilidad. Un nodo local con volumen persistente tolera reinicio, **no** pérdida del disco ni brinda alta disponibilidad. Producción necesitaría dimensionamiento y réplica, por ejemplo tres nodos; no se promete un free tier administrado capaz de sostener toda la carga.
- PostgreSQL outbox: PENDING/IN_FLIGHT/FAILED no se purgan automáticamente. PUBLISHED se conserva al menos 7 días y luego se purga por lotes. El disco es finito: una caída indefinida exige ampliar capacidad o rechazar nuevas escrituras antes de perder atomicidad. No se promete disponibilidad ilimitada.
- Inbox y claves de deduplicación: retener al menos 90 días desde recepción; la ventana máxima de redrive automático será 30 días. Mensajes más antiguos quedan en revisión y no disparan envíos automáticamente, aunque falte su entrada de deduplicación. La conservación indefinida de DLQ no autoriza replay indefinido.

No se crean colas de retry temporizadas: el servicio consumidor usa trabajos persistentes con `nextAttemptAt`, límite de intentos y backoff. Así no se necesita un plugin de mensajes demorados ni múltiples transferencias de cola sólo para esperar. La DLQ sigue siendo una cola real para mensajes no procesables; los fallos de envío se exportan a ella mediante una outbox propia del consumidor.

## 3. Contratos de eventos

Contrato de integración independiente de JPA, DTO REST y clases Java. JSON UTF-8, tamaño total máximo 16 KiB. Envelope obligatorio:

| Campo | Regla |
| --- | --- |
| messageId | UUID del hecho, generado una vez al persistir. Conservado en retry, redelivery y redrive; AMQP delivery tag no lo sustituye |
| type | Uno de reservation.created, reservation.modified, reservation.cancelled, reservation.confirmed |
| schemaVersion | Entero 1; versión del contrato, no de la reserva |
| occurredAt | Fecha UTC RFC 3339 del hecho; no cambiar al republicar |
| correlationId | UUID opaco generado/validado por el servidor y persistido junto al evento; correlaciona operación HTTP y mensaje sin incluir token, usuario ni query string |
| source | Valor estable `reservations`; autenticidad respaldada por ACL del publicador, no por confiar en este texto |
| payload | Objeto del tipo de evento con campos permitidos explícitamente |

Payload de v1 común a los cuatro hechos: `reservationId` y `userId` como strings decimales positivos, `reservationVersion` como entero >=0 hasta 2^53-1 para interoperabilidad, `itineraryRef: {id: string decimal positivo}`. El tipo identifica el cambio; no se duplica un estado que pueda contradecirlo. Los IDs strings evitan pérdida de precisión de identificadores BIGINT en clientes JavaScript. `reservationVersion` es la versión resultante comprometida, no el ETag HTTP ni un timestamp.

Se proyecta ItinerarySummary a una **referencia mínima**, sin rutas, horarios, nombres, precio, moneda, documentos ni email. El resumen de dominio puede seguir teniendo otros campos; no se serializa automáticamente. El aviso v1 es genérico y remite al usuario a consultar su reserva autenticada. Si se necesita un aviso con detalles de viaje, habrá que acordar finalidad, minimización y contrato autorizado adicional; no recuperarlos por un endpoint público ni insertar el agregado entero en el mensaje. userId y reservationId son referencias seudónimas que igualmente requieren ACL, cifrado en tránsito y control de logs.

### reservation.created

Se emite una vez por alta comprometida, versión inicial 0. No implica pago ni asiento garantizado por una aerolínea.

```json
{
  "messageId": "47b57a2c-5a60-42aa-b60c-bb9c55d66db1",
  "type": "reservation.created",
  "schemaVersion": 1,
  "occurredAt": "2026-11-04T14:00:00Z",
  "correlationId": "75211046-91f5-47dc-a105-e4f89a4ca8c1",
  "source": "reservations",
  "payload": {
    "reservationId": "1052",
    "userId": "74",
    "reservationVersion": 0,
    "itineraryRef": {"id": "36"}
  }
}
```

### reservation.modified

Se emite después de una modificación real; versión resultante 1 en el ejemplo. No incluye diff, pasajeros ni motivos de texto libre.

```json
{
  "messageId": "4b36db91-dce9-4db0-ad96-861bd84be4db",
  "type": "reservation.modified",
  "schemaVersion": 1,
  "occurredAt": "2026-11-04T14:05:00Z",
  "correlationId": "dd4ad8eb-dd4c-457c-8ac9-e8f35bc3aaf2",
  "source": "reservations",
  "payload": {
    "reservationId": "1052",
    "userId": "74",
    "reservationVersion": 1,
    "itineraryRef": {"id": "37"}
  }
}
```

### reservation.confirmed — reservado, no implementado en este checkout

Sólo podrá emitirse cuando exista una transición de confirmación válida y comprometida. No se deriva de CREATED ni de un confirm de RabbitMQ. El ejemplo describe el futuro contrato, no un estado que la aplicación actual soporte.

```json
{
  "messageId": "02665aeb-2427-4686-8db7-9b26196ab6d5",
  "type": "reservation.confirmed",
  "schemaVersion": 1,
  "occurredAt": "2026-11-04T14:10:00Z",
  "correlationId": "f3142338-3f3a-40c0-ae13-ac40f6613834",
  "source": "reservations",
  "payload": {
    "reservationId": "1052",
    "userId": "74",
    "reservationVersion": 2,
    "itineraryRef": {"id": "37"}
  }
}
```

### reservation.cancelled

Se emite al persistir la cancelación. No significa reembolso ni confirma que se haya entregado un aviso. Versión 3 en esta secuencia ilustrativa que incluye la futura confirmación; en el flujo actual podría ser 2.

```json
{
  "messageId": "ea97872c-d3b4-4598-9246-873f422af264",
  "type": "reservation.cancelled",
  "schemaVersion": 1,
  "occurredAt": "2026-11-04T14:15:00Z",
  "correlationId": "6af7538f-3c31-40d7-8837-aa5d52b69bf2",
  "source": "reservations",
  "payload": {
    "reservationId": "1052",
    "userId": "74",
    "reservationVersion": 3,
    "itineraryRef": {"id": "37"}
  }
}
```

### Contrato de dead letter

No es un quinto evento de negocio. La DLQ conserva exactamente el envelope/payload original. Para rechazos del consumidor se añaden headers permitidos `failure-code` (SCHEMA_INVALID, UNSUPPORTED_VERSION, INBOX_CONFLICT, DELIVERY_FAILED, DELIVERY_UNKNOWN), `failed-at`, `consumer` y `attempts`. Para el dead-lettering nativo, el broker añade sus metadatos de muerte/redelivery. No se transporta stack trace, respuesta del proveedor, destinatario, body HTTP ni credenciales. Si el JSON no puede validarse, no se lo interpreta para ejecutar efectos; queda aislado con acceso operativo. Los productores aprobados validan la allowlist antes de enviar para evitar introducir datos sensibles incluso en cuarentena.

### Evolución

- Los JSON Schema versionados se incorporarán bajo `docs/messaging/schemas/v1/`, con ejemplos y tests de compatibilidad. En v1 sólo se agregan campos opcionales de semántica independiente; no se renombra, elimina, cambia tipo/unidad ni convierte un campo opcional en obligatorio.
- Lectores toleran campos opcionales desconocidos; productores usan allowlist estricta de campos aprobados y no vuelcan objetos completos. Un tipo o versión mayor desconocido se estaciona/DLQ, nunca se procesa como otro tipo.
- Un cambio incompatible usa schemaVersion=2, routing key `.v2` y exchange `reservations.events.v2`; coexistencia temporal y migración de consumidores con plazo explícito. Mantener messageId del mismo hecho entre versiones y una deduplicación lógica común si un consumidor recibe ambas, para evitar doble notificación.
- Nuevos hechos de negocio se agregan con bindings explícitos; la actualización de transporte no altera DomainEvent ni requiere incluir clases AMQP en domain/application.

## 4. Entrega, duplicados, orden y reintentos

### Camino de publicación

1. Autorización/validación + reserva + auditoría + fila outbox en una transacción PostgreSQL. Si falla la outbox, rollback. La API retorna después del commit; nunca espera al consumidor ni a RabbitMQ.
2. Scheduler opt-in despierta cada 5 s y reclama hasta 50 pendientes mediante `FOR UPDATE SKIP LOCKED`, actualizando un lease/claimToken y `nextAttemptAt` en transacción corta. Múltiples instancias no reclaman simultáneamente la misma fila mientras su lease sea válido.
3. Fuera de la transacción DB, mapper de infraestructura valida el snapshot de integración, publica mensaje persistente con mandatory y espera confirm con presupuesto finito del adaptador broker. Proposed settings: conexión 3 s, confirm 5 s, lease 30 s, concurrencia 4, todos configurables. Reclamar sólo capacidad disponible o renovar leases; no reclamar 50 filas con un lease que vence mientras esperan envío secuencial.
4. Con confirm positivo y sin return, actualiza `publishedAt`/PUBLISHED condicionando por claimToken. Timeout, nack, unroutable o caída mantiene pendiente; se libera/reclama al vencer el lease. Confirmar el broker y caer antes de actualizar PostgreSQL produce un duplicado esperado con el mismo messageId. No hay exactly-once.
5. Backoff con jitter y contador persistente, máximo 5 intentos por ciclo. Agotamiento pasa a FAILED/estacionamiento **en PostgreSQL**, genera alerta y requiere redrive autorizado después de corregir el problema; no se afirma haber enviado a una DLQ cuando el broker estaba caído. La garantía implica conservación y recuperación operativa, no entrega eventual automática si nadie interviene.

Un fallo aislado no corta el lote. El broker no forma parte de liveness ni del arranque obligatorio; se muestra degradación y backlog en métricas. Un error prolongado no revierte reservas ya comprometidas. El relay republica un hecho con ID estable; no reejecuta POST/PUT/DELETE, pago ni envío no idempotente.

### Consumo y efectos

El consumidor valida tamaño, tipo, versión y referencias; en una sola transacción inserta inbox con UNIQUE(source,messageId), actualiza cursor por reserva y crea trabajo idempotente UNIQUE(messageId,canal,plantilla). Sólo después hace ACK. Si se cae antes de commit, habrá redelivery; después de commit y antes de ACK, la entrada duplicada permite ACK sin otro trabajo. Dos mensajes con igual source/messageId y contenido diferente son un conflicto y se aíslan; un hash del contenido permite detectarlo.

RabbitMQ no garantiza el orden de ejecución al usar consumidores concurrentes y redelivery. [Orden de colas](https://www.rabbitmq.com/docs/queues). La política de negocio propuesta para estos **avisos informativos** es “última versión conocida”: serializar cambios de cursor/trabajo por reservationId en la BD del consumidor; si llega una versión mayor, avanzar y marcar trabajos viejos no enviados como superseded; una versión menor recibida después se registra como obsoleta y no envía aviso. Un mismo número de versión con hechos incompatibles se estaciona. No se espera una secuencia sin huecos ni se reconstruye el dominio desde esta cola.

El worker vuelve a comprobar la versión vigente antes de enviar; no puede retirar un correo ya enviado ni conocer un evento nuevo que aún no llegó. Una cancelación conocida impide iniciar una confirmación vieja; una confirmación en vuelo antes de conocer esa cancelación puede entregarse antes del aviso de cancelación. Por eso el texto es un aviso fechado y dirige al estado actual autenticado. Esta decisión permite omitir avisos intermedios obsoletos, no eventos de auditoría. Si el negocio exige entregar todos en orden, será necesario otro contrato de secuencia, buffering/reconciliación y particionamiento; no se promete aquí.

Deduplicar el inbox no convierte el envío externo en exactly-once. Sólo se reintenta automáticamente un envío si el proveedor ofrece idempotencia verificable y se reutiliza la misma clave durante toda su ventana de retención. Sin esa garantía, un timeout/resultado ambiguo queda DELIVERY_UNKNOWN y requiere consultar/reconciliar; no se repite el POST. Los trabajos idempotentes pueden usar backoff persistente de 30 s, 2 min, 10 min y 30 min, hasta 5 intentos totales; los fallos permanentes no se reintentan. Agotamiento genera una fila de outbox de fallos de Notificaciones, luego enviada a su DLQ con confirms; el trabajo original permanece durable hasta esa transferencia.

## 5. Webhooks

**No se incorpora webhook de entrada en esta etapa.** No hay proveedor de pagos elegido, contrato de callback ni necesidad de cambiar una reserva por la entrega de un email. Reservas no necesita recibir “correo entregado” para completar su operación. Un webhook sin emisor real sólo ampliaría superficie y requeriría inventar credenciales/firmas.

Si el proveedor de notificaciones ofrece receipts, el receptor futuro pertenece a Notificaciones, como adaptador de entrada independiente. Si se añaden pagos, un callback de pago será otro adaptador, separado del JWT de frontends: verificar firma/HMAC del body crudo según contrato real, timestamp/ventana antireplay, ID de evento único e inbox transaccional; secretos externos/rotación, límites de tamaño/tasa y ACK sólo tras persistir. Allowlist de IP es complementaria, no autenticación. No se autoriza un cambio de reserva por un payload sin verificar o una llamada síncrona no persistida. Esa integración exige una decisión y pruebas propias.

## 6. Cambios propuestos por paquete

Rutas Java relativas a `src/main/java/com/example/reservations/`. Tabla de implementación futura; ninguna de estas clases nuevas se crea como código en esta entrega de diseño.

| Paquete/archivo | Conservar | Reemplazar o agregar |
| --- | --- | --- |
| domain/model/ReservationEvent, Reserva | Hechos de dominio actuales, invariantes y versión | Ninguna dependencia AMQP ni cambio de forma por transporte. confirmed sólo al implementar su transición de negocio |
| application/port/out/ReservationStore | saveWithEvent como unidad atómica reserva/evento/auditoría | No dividir enqueue en otra transacción |
| application/port/out | Puertos puros | Añadir OutboxDispatchPort con claimBatch/markPublished/reschedule/park y tokens de lease; IntegrationEventPublisher publica un snapshot neutral y devuelve resultado de aceptación del broker |
| application/port/out/NotificationGateway | Ningún caso de uso lo llama hoy | Deprecarlo/sustituirlo por publicación genérica de eventos; no implementar un envío HTTP directo desde Reservas. En la variante de la consigna, migrar NotificationPort por la misma razón |
| application/outbox | Aislamiento del negocio respecto del transporte | Añadir OutboxDispatcherService, política de intentos/backoff/lease y un contrato neutral de snapshot sin imports Spring/AMQP |
| infrastructure/adapter/out/persistence | OutboxJpa, persistencia atómica y auditoría actuales | Extender outbox con status, attempts, nextAttemptAt, leaseUntil, claimToken, failureCode, schemaVersion y correlationId; índice de pendientes. Guardar userId propietario e itineraryId en snapshot al commit, nunca actorId como destinatario |
| infrastructure/adapter/out/outbox | PostgreSQL como fuente durable | Implementar claim/persistencia/estacionamiento. Si existe InMemoryEventOutbox en otra rama, dejarlo sólo como fake de pruebas; no activar memoria en runtime ni como fallback ante fallo DB |
| infrastructure/adapter/out/messaging | — | RabbitMqEventPublisher y mapper de integración allowlist; confirms/returns, presupuestos finitos, JSON y límites. El adaptador conoce el exchange, no colas de consumidores |
| infrastructure/adapter/in/scheduling | Modelo de disparo periódico, si existe | Scheduler condicional, batch 50/intervalo 5 s configurables, leases/concurrencia. Se puede conservar el scheduler descrito en la consigna cambiando el puerto llamado |
| infrastructure/config | Configuración por entorno | MessagingConfiguration opt-in y sin conexión obligatoria al iniciar. Beans AMQP sólo fuera del núcleo; reintentos de conexión controlados, sin bloquear la API |
| infrastructure/adapter/out/notification | No enviar avisos desde el request de reserva | Retirar LoggingNotificationAdapter si existe como stub; no confundir un log con entrega. El verdadero proveedor y su NotificationDeliveryPort pertenecen al servicio Notificaciones |
| src/main/resources/db/migration | V1–V3 inmutables | Futura V4 para outbox durable despachable. No editar migraciones aplicadas ni convertir registros antiguos en eventos confirmed |
| Servicio Notificaciones, repositorio propio | Servicio separado | Adaptador AMQP de entrada, inbox, cursor por reserva, trabajos, directorio/contactos, proveedor, outbox de fallos y control operativo. No crear otro microservicio de pagos sin necesidad |
| compose.yaml + infra/rabbitmq | PostgreSQL/Redis existentes | Futuro servicio RabbitMQ en perfil messaging, volumen persistente, healthcheck y definitions/policies; imagen oficial con versión/digest fijados al implementar. Puertos publicados sólo en loopback. Secretos por entorno ignorado por Git; ninguna credencial productiva |
| docs/messaging/schemas y tests | Contrato REST sin cambios | JSON Schemas, fixtures de los cuatro tipos, compatibilidad y pruebas de seguridad/entrega; ArchUnit prohíbe AMQP en domain/application |

### Tratamiento de eventos históricos

La outbox actual guarda metadatos mínimos, pero carece de userId, itineraryRef y correlationId en JSON. Para nuevas filas, el snapshot se captura durante la escritura original, después de asignar ID/versión. Para filas antiguas, no consultar el itinerario actual y presentarlo como si fuese el histórico: una modificación posterior lo haría falso. Auditar qué datos son reconstruibles; enriquecer sólo con evidencia histórica válida o estacionar las filas como LEGACY_REVIEW y resolver operativamente. No generar una correlación inventada que afirme pertenecer al request original. Esta migración es un prerrequisito antes de activar el relay sobre pendientes existentes.

### Arranque y pruebas sin broker

`reservations.messaging.enabled=false` por defecto: la API y las pruebas unitarias arrancan sin RabbitMQ; **se sigue guardando outbox**, nunca se marca publicada por estar deshabilitado. Al habilitarlo, un broker caído pausa/degrada el relay y acumula pendientes. El perfil Compose messaging es opcional y no se agrega depends_on obligatorio a la aplicación. Las pruebas unitarias usan puertos fake/mocks; integración AMQP se ejecuta en perfil explícito contra Docker/Testcontainers.

Criterios de aceptación de la implementación posterior: rollback reserva/outbox; caída antes/después de confirm; unroutable; claims concurrentes y lease vencido; duplicado antes/después de ACK; versión 3 antes de 1; poison message a DLQ; DLQ llena o ausente sin pérdida; replay fuera de ventana bloqueado; secreto/PII ausentes; broker no disponible durante startup; POST no idempotente con resultado ambiguo sin retry. No se afirma que estas pruebas existan o hayan pasado en esta etapa de diseño.

## Entregable

Se crea este documento de decisión y topología. No se modifica Compose, no se instala RabbitMQ y no se habilitan publicaciones ni callbacks. Los números de capacidad, retención y presupuestos son decisiones iniciales explícitas a validar bajo carga antes de producción.
