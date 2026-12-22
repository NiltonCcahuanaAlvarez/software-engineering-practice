# ADR 0015 — Mensajería durable, recuperación y consumidor de referencia

Fecha: 2026-11-04. Estado: implementado; integración con proveedor real de notificaciones pendiente. **Parcialmente reemplazado por [ADR 0018](0018-structured-ecs-logging-with-correlation.md):** el `correlationId` del evento es el id de la petición HTTP cuando existe (la sección «Idempotencia, orden y privacidad» decía lo contrario); el resto sigue vigente.

## Contexto real

Se conservan `com.example.reservations`, `/api/v1/reservas`, Java 21 y Spring Boot 3.5.16. El checkout tenía outbox PostgreSQL, no InMemoryEventOutbox. V4 agrega `outbox_message` como ledger de despacho y conserva `reservation_outbox` como histórico atómico existente. Reserva, ambos registros de evento y auditoría se escriben dentro de la misma transacción. V1–V3 no se modifican. Los puertos anteriores no cambian de firma; se agregan puertos específicos sin tipos de RabbitMQ.

Los tres hechos productivos siguen siendo created/modified/cancelled. Confirmed está reservado en el contrato y el binding, pero no se inventa una transición de dominio ni un endpoint. El catálogo HTTP conserva sus decisiones anteriores. No se agrega seguridad alternativa ni se habilitan JWT simulados en runtime.

## Transporte y ejecución

RabbitMQ 4.2-management corre bajo el perfil Compose opcional `messaging`, con volumen propio y puertos sólo en loopback. El cliente Java usa la versión gestionada por Spring Boot. Las credenciales se toman de variables de entorno; `.env.example` contiene exclusivamente valores locales. En producción se exige TLS con verificación de hostname. El perfil prod rechaza habilitar el consumidor local de referencia como si fuera un servicio de envío real.

El exchange `reservations.events.v1` es topic y enruta los cuatro tipos `.v1` a `notifications.reservations.v1`. El exchange direct `notifications.dead.v1` enruta `notifications.reservations.failed.v1` a `notifications.reservations.v1.dlq`. Todas las colas son quorum durables, sin TTL y con 10 MiB de cuerpos máximos/overflow reject-publish. Un nodo local no ofrece HA. El tag minor 4.2 debe fijarse a un digest validado en un despliegue productivo.

Se elige publicación confirmada con mandatory y consumo con ACK manual. La topología se declara al conectar, no al arrancar la API. Las cuentas de broker requieren permisos limitados a estos nombres en su vhost. El runtime no acepta URLs de broker desde solicitudes HTTP. Los confirms no significan que el usuario haya recibido un aviso. Referencia: [RabbitMQ confirms](https://www.rabbitmq.com/docs/confirms).

La conexión tiene presupuesto de 3 s y el confirm/RPC de canal 5 s, configurables entre 100 ms y 10 s. No hay recuperación automática oculta del cliente. El scheduler de infraestructura reclama una fila por vez hasta 50, con lease de 30 s y token de propietario; no reclama 50 filas que quedarían esperando con el lease vencido. Publica fuera de la transacción DB. Dos instancias pueden procesar filas diferentes; ninguna puede actualizar una fila reclamada después por otra usando un token viejo. Un crash después del confirm puede producir duplicados: no se promete exactly-once.

Con `reservations.messaging.enabled=false` no se crea conexión ni scheduler de despacho. El fallback local es **acumulación durable**, no un adaptador que finge éxito ni una cola en memoria. Con broker habilitado pero caído, los fallos se conservan y reprograman. El broker nunca participa del request de reservas. `reservations.outbox.dispatch-enabled=false` permite detener el bucle de publicación/consumo de referencia sin perder filas.

## Reintentos y DLQ

Procesamiento/publicación normal: máximo 5 intentos, backoff exponencial de 30 s con jitter ±20%, base acotada a 30 minutos. Un error permanente no se reprocesa; se crea intención durable de dead letter. Un resultado externo UNKNOWN se estaciona y no se reintenta automáticamente. Cada lote continúa después de un fallo aislado.

Si el broker está caído, no se puede prometer que exista instantáneamente una copia en su DLQ: `outbox_message(destination=DEAD)` conserva la intención. Su transferencia a DLQ se reintenta a frecuencia acotada hasta obtener confirm; no se descarta por alcanzar el límite de procesamiento de negocio. Son reintentos de custodia de un mismo mensaje, no nuevos intentos de enviar correos. La indisponibilidad infinita exige intervención/capacidad adicional.

Cambio respecto de D13: no se usa dead-lettering nativo después de cinco redeliveries. El consumidor primero persiste inbox o cuarentena y recién entonces hace ACK. Los fallos permanentes y agotados se publican por la outbox a la DLQ real con confirms. Esto permite limpiar mensajes inválidos antes de que entren en la DLQ. Las colas tienen delivery-limit deshabilitado, para que un fallo sistémico del inbox no convierta mensajes válidos en poison messages.

Ante caída del inbox, el adaptador de entrada conserva un delivery sin ACK y pausa con espera exponencial hasta 60 s. No hace nack/requeue en caliente. Si la conexión/proceso muere, RabbitMQ reentrega y la deduplicación durable absorbe el duplicado. El consumidor usa polling acotado; no tiene lógica de reserva ni interpreta destinatarios.

## Idempotencia, orden y privacidad

`notification_inbox.id` y `notification_work.id` son únicos. La aceptación del inbox, avancer y creación del trabajo comparten transacción. El efecto de referencia registra sólo el UUID en `notification_local_effect`, con INSERT ON CONFLICT DO NOTHING. Esta tabla prueba una aceptación local, **no** envío ni entrega de email, SMS o push.

La identidad del productor está fijada a `reservations`; por eso UUID es equivalente a `(source,messageId)` en este contrato. El fingerprint semántico usa tipo, instante normalizado, IDs y versión de reserva, excluyendo versión de representación/correlación. El lector acepta v1 y una representación v2 de igual forma y significado para compatibilidad; el productor y los bindings emiten sólo v1. No se asume que cualquier futuro v2 sea compatible: un cambio de significado requiere otro normalizador y tests. Otras versiones se aíslan. Igual ID con otro significado genera cuarentena, no un segundo efecto.

El cursor por reserva se bloquea durante aceptación. Eventos antiguos quedan SUPERSEDED; los trabajadores vuelven a verificar la versión antes del efecto. No se promete retirar un efecto ya en vuelo. Los mensajes de más de 30 días o más de 60 s en el futuro quedan en revisión; no disparan efectos. Este límite permite purgar deduplicación después de 90 días sin autorizar replay antiguo.

Los productores guardan sólo envelope y referencias permitidas; nunca serializan Reserva ni pasajeros. CorrelationId usa el UUID persistido del evento como correlación del pipeline; no se afirma que sea el X-Request-ID histórico HTTP. Un contrato que necesite correlación HTTP deberá propagarla explícitamente en otra etapa. El codec rechaza campos desconocidos, cuerpos mayores de 16 KiB y contenido inválido. Las representaciones incompatibles no se descartan silenciosamente.

Para un body no confiable, la DLQ conserva únicamente un marcador INVALID_EVENT y hash SHA-256, no el original que podría contener PII. Se prioriza minimización sobre recuperar un body arbitrario. Para eventos válidos conserva el contrato mínimo original. failure_code de la outbox permite inspección sin copiar excepciones. Los adaptadores no registran payloads, credenciales ni respuestas del proveedor.

## Recuperación operativa: H1–H4

- H1: `recover_notification(messageId,requestId)` reactiva el trabajo FAILED original; no republica ciegamente el evento contra un inbox que lo ignoraría. La operación es transaccional, idempotente por requestId y auditada con current_user. DONE/UNKNOWN no se reactivan automáticamente. Si el nuevo intento vuelve a fallar, se renueva la intención DEAD aun cuando una transferencia anterior haya sido confirmada.
- `recover_publication(messageId,requestId)` permite republicar desde una intención DEAD ya entregada al broker sólo si no existe inbox, el payload es del productor permitido y está dentro de 30 días. No aplica a un trabajo ya recibido. La inspección/ACK de la DLQ es una acción administrativa posterior y explícita, no un consumidor automático que vacía fallos.
- H2: fingerprint semántico independiente de versión de representación; tests de equivalencia v1/v2 y de colisión real.
- H3: plantilla runtime agrega lectura/actualización del histórico outbox y CRUD mínimo del ledger; mantiene prohibida la mutación de auditoría. Una prueba aplica exactamente esa plantilla bajo un rol NOLOGIN efímero y ejecuta el claim real. Las funciones de recuperación no se conceden a PUBLIC ni al runtime; existe una plantilla separada de operador.
- H4: pausa antes del ACK cuando falla el inbox, sin consumir un delivery-limit pequeño. Test con broker real y fallo inyectado del caso de uso.

## Observabilidad y retención

Micrometer expone `reservations.messaging.pending`, `oldest.seconds`, `dispatched`, `failed`, `dlq.size` y `sample.epoch`. Son gauges muestreados cada 10 s, no etiquetas por usuario/reserva. dispatched cuenta filas EVENT publicadas aún retenidas; no es un contador histórico infinito. failed incluye DEAD y LEGACY_REVIEW. dlq.size=-1 significa desconocido/deshabilitado, nunca cola vacía. sample.epoch=0 indica fallo de muestreo DB. El endpoint Actuator conserva `operations:read`.

El muestreo consulta sólo contadores y fechas, sin bodies; su contacto con el broker está fuera de HTTP. La DLQ puede tener entregas no confirmadas de un operador que no figuren como ready; su gauge usa el conteo ready de la declaración pasiva. No sustituye un monitor externo de alertas o el conteo total de management.

`scripts/messaging-retention.sql` es mantenimiento administrativo explícito: elimina trabajos terminales resueltos e inbox de más de 90 días y EVENT publicados de más de 7 días. No purga DEAD, FAILED, UNKNOWN, LEGACY_REVIEW ni trabajo pendiente. No se configura un cron ni se borra la outbox histórica/auditoría del usuario automáticamente. Se necesita programar y supervisar mantenimiento y alertas en cada despliegue.

## Migración y límites de esta entrega

Los pendientes pre-V4 se copian a LEGACY_REVIEW: no contienen destinatario/itinerario/correlación suficientes para inventar su snapshot. Las nuevas reservas capturan referencias en la transacción original. Se conserva el contrato HTTP y las pruebas de atomicidad previas.

El consumidor vive como adaptador de referencia opt-in dentro del módulo para que se pueda ejecutar y probar sin un servicio de notificaciones elegido. Su almacenamiento y puertos permiten extraerlo posteriormente; no se afirma que ya exista un despliegue separado. Un proveedor real requiere su adaptador idempotente, contactos autorizados, credenciales y pruebas de reconciliación. El perfil prod bloquea este consumidor local para evitar confundir aceptación de prueba con entrega real.

Quedan pendientes el emisor de identidad real, proveedor de notificaciones, cifrado operativo, alertas externas, alta disponibilidad y dimensionamiento. No se reintentan operaciones HTTP no idempotentes y no se incorporan pagos ni callbacks.

> Vista arquitectónica de lo que este ADR decide: [docs/28-diagramas-c4.md](../28-diagramas-c4.md) (enlace añadido en la etapa 28; el resto del ADR no cambió).
