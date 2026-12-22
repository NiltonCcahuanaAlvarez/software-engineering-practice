# ADR 0013 — Eventos de negocio sobre RabbitMQ con outbox transaccional en PostgreSQL

- **Estado:** Aceptada; el tratamiento de los *dead letters* quedó **reemplazado en parte por 0015** (no se usa el dead-lettering nativo tras cinco redeliveries que aquí se proponía)
- **Fecha de la decisión:** 2026-11-04
- **Redactado:** 2026-11-09 (ADR retrospectivo)
- **Etapa de origen:** 13 (revisado en 14)
- **Documentos:** `docs/13-topologia-mensajeria.md`, `docs/14-revision-event-driven.md` · diagramas C4: [docs/28](../28-diagramas-c4.md)
- **Relacionados:** complementa 0015 (garantías de entrega, recuperación y retención); 0002 (V2 y V4 crean las tablas); 0001 (el broker queda fuera del núcleo); 0016 (circuito del despachador)
- **Custodia:** `ArchitectureTest.broker_stays_outside_core`, `RabbitMessagingIT` (`consumerCanBeOfflineAndMessagesRemainDurable`, `unroutablePublishIsPermanentAndTheTopologyHealsForTheNextMessages`), `PostgresPersistenceIT.createsRoundTripsSharedReferencesAndAtomicOutbox`, `RabbitEventPublisher`

## Contexto

Crear, modificar o cancelar una reserva debe avisar a otros sistemas (notificaciones) sin que la API dependa de que ese sistema esté vivo. No hay un servicio de notificaciones ni un proveedor elegido; el presupuesto no admite un broker administrado de pago. El código ya guardaba un evento en PostgreSQL junto con la reserva (`reservation_outbox`, V2). El `NotificationGateway` existente era un puerto sin implementación.

## Decisión

**RabbitMQ autohospedado**, opt-in con el perfil de Compose `messaging` (`rabbitmq:4.2-management`). Reservas publica **hechos** (`created`, `modified`, `cancelled`; `confirmed` queda reservado sin transición de dominio) en el exchange topic `reservations.events.v1`; la cola durable `notifications.reservations.v1` es del consumidor. La publicación sale de una **outbox transaccional**: reserva, evento y auditoría se escriben en la misma transacción de PostgreSQL, y un planificador (`reservations.outbox.dispatch-interval=5000` ms) publica **fuera** de esa transacción con confirmaciones y `mandatory`. Una reclamación con lease (`FOR UPDATE SKIP LOCKED`) permite varias instancias. El consumidor guarda un inbox y trabajos propios; Redis no es broker ni almacén de deduplicación. La API responde después del commit y **nunca espera al broker**.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Kafka / streams | El alcance necesita entrega de trabajo, aislamiento por consumidor y dead letters, no un histórico reproducible (`docs/13`) | Replay masivo, reconstrucción de proyecciones o varios consumidores con *offsets* independientes durante meses |
| Cola directa de órdenes `send-email` | Acoplaría Reservas a un efecto y a un destinatario técnico; aquí solo publica lo ocurrido | — |
| Redis como broker o almacén de deduplicación | Redis es caché opcional y no durable para este fin (0010) | — |
| Publicar desde el caso de uso sin outbox | No se registró como evaluada: la outbox existía desde V2 | — |
| Webhooks de entrada | No hay proveedor de pagos ni contrato de callback; ampliarían la superficie sin emisor real | Un proveedor con *receipts* o pagos |
| Broker administrado | Sin plan gratuito capaz de sostener la carga (`docs/13`) | Un plan administrado disponible |

## Consecuencias

**Mejora**
- Un consumidor caído no pierde mensajes (`RabbitMessagingIT.consumerCanBeOfflineAndMessagesRemainDurable`) y, con el broker caído, la API sigue reservando: los eventos se conservan en `outbox_message` y se reprograman (0015).
- Reserva, evento y auditoría son atómicos: si falla la outbox, la reserva se revierte (`PostgresPersistenceIT.createsRoundTripsSharedReferencesAndAtomicOutbox`).
- Los casos de uso no conocen a los consumidores (`ArchitectureTest.broker_stays_outside_core`). Sumar un consumidor nuevo exige declarar su cola y sus *bindings* en `RabbitEventPublisher` (el adaptador), no en el núcleo.

**Empeora / deuda y riesgos aceptados**
- **At-least-once, no exactly-once**: confirmar el broker y caer antes de actualizar PostgreSQL produce un duplicado con el mismo `messageId`; el orden entre mensajes no está garantizado (el consumidor trabaja con «última versión conocida»).
- La outbox crece: `PUBLISHED` se purga tras 7 días con un script administrativo (`scripts/messaging-retention.sql`, 0015); sin mantenimiento programado el disco se llena.
- Un nodo local no ofrece alta disponibilidad; el tag `rabbitmq:4.2-management` de `compose.yaml` no está fijado por digest.
- La cola y sus *bindings* deben aprovisionarse antes de habilitar el relay; un evento sin ruta queda pendiente (`mandatory`).
- El consumidor vive dentro del mismo módulo como adaptador de referencia: no hay un servicio de notificaciones real (0015).

> **Corrección (etapa 27, 2026-11-09):** decía que se añaden colas «sin tocar el código de reservas»; la topología se declara en el adaptador `RabbitEventPublisher` (H14).
