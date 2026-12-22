# ADR 0018 — Logging estructurado en formato ECS con el soporte nativo de Spring Boot y correlación por petición

- **Estado:** Aceptada. **Reemplaza en parte a 0012** (allí el `requestId` lo generaba siempre el servidor; ahora se acepta el del cliente si es un UUID canónico) **y a 0015** (allí el `correlationId` del evento era el id del evento; ahora es el id de la petición cuando existe)
- **Fecha de la decisión:** 2026-11-07
- **Redactado:** 2026-11-09 (ADR retrospectivo)
- **Etapa de origen:** 19 (diseño), 20 (auditoría) y 21 (implementación)
- **Documentos:** `docs/19-observabilidad.md` §1 y §3, `docs/20-auditoria-observabilidad.md`, `docs/21-implementacion-observabilidad.md`
- **Relacionados:** 0012 y 0015 (lo que reemplaza en parte), 0026 (la referencia de actor), 0001 (reglas ArchUnit de logging), 0013 (la correlación cruza el broker), 0021 (las métricas se apoyan en estos nombres)
- **Custodia:** `StructuredLogShapeTest` (5 pruebas), `RedactingJsonCustomizerTest`, `RabbitMessagingIT.theCorrelationOfTheOriginatingRequestCrossesTheBrokerAndIsOpenWhileTheInboxDecides`, `ArchitectureTest` (`domain_neither_logs_nor_measures`, `application_logs_only_through_the_slf4j_api`)

## Contexto

Los logs eran texto con datos interpolados: imposibles de consultar por campo y con riesgo de colar datos personales. El MDC no se usaba en ninguna parte y el `correlationId` del evento era el id del evento, no el de la petición, así que no se podía seguir una reserva de la petición HTTP al consumidor. Los datos personales no pueden llegar a los logs, y el soporte nativo de Spring Boot evita una dependencia más que mantener (`docs/19` §1.1).

## Decisión

Formato **ECS** con el soporte nativo de Spring Boot 3.5 (`logging.structured.format.console=ecs`), sin dependencias nuevas. El `message` es una **frase constante**; todo dato va en un campo, con la API fluida de SLF4J 2 (`log.atInfo().addKeyValue(...)`). El campo `event` pertenece a un **catálogo cerrado** que una prueba comprueba. Un personalizador (`RedactingJsonCustomizer`) es la última red contra JWT, `Bearer` y emails. El `correlationId` y el `actorRef` viajan **solo por el MDC**, a través del puerto `LogContext` para que `application` no conozca el MDC. `RequestSafetyFilter` acepta el id del cliente (`X-Request-ID`, y `X-Correlation-Id` como alias) **solo si es un UUID canónico**; si no, genera uno. El id viaja al evento, al broker y al consumidor (`ReservationPersistenceAdapter` lo toma de la petición; sin petición, por ejemplo en un ciclo programado, el evento conserva su propio id). En el perfil `local` la consola es legible y el JSON ECS va a `logs/reservations.json`.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| `logstash-logback-encoder` | Una dependencia más para algo que el framework ya hace (`docs/19` §1.1) | Un campo que el soporte nativo no pueda producir |
| Texto con mensaje interpolado | No se consulta por campo y mezcla datos con la frase (la prueba `noClassicInterpolatedLogCallsRemain` lo impide) | — |
| Aceptar cualquier `X-Request-ID` del cliente | Permitiría inyectar texto en el log y superar el largo del campo | — |
| `PiiMasker` / `LogSanitizer` | No existen: los datos personales no llegan a los logs por construcción, y el JSON escapa los saltos de línea | Un dato personal que sí deba loguearse |

## Consecuencias

**Mejora**
- Se puede buscar por `event` o `correlationId`: una sola búsqueda sigue una reserva de la petición al consumidor (`RabbitMessagingIT.theCorrelationOfTheOriginatingRequestCrossesTheBrokerAndIsOpenWhileTheInboxDecides`).
- Ninguna llamada de log interpola datos ni escribe el mensaje de una excepción (`StructuredLogShapeTest.noLogStatementWritesAnExceptionMessageOrAttachesAThrowable`).

**Empeora / deuda y riesgos aceptados**
- La ejecución real encontró defectos que el diseño no veía: ECS **anida** los nombres con punto (`http.request.method`) y una clave repetida en MDC y en el par clave-valor **hace perder el registro completo**; por eso `actorRef` y `correlationId` solo van por MDC (`StructuredLogShapeTest.actorRefAndCorrelationIdTravelOnlyThroughTheMdc`).
- Los datos personales dependen de una disciplina comprobada por pruebas, no de un enmascarado general; el personalizador es una red, con límite de 8192 caracteres.
- Cada llamada nueva de log debe seguir el estilo fluido con mensaje constante; las excepciones no se registran con su mensaje.
- El id del cliente es **seudónimo no autenticado**: un cliente puede elegir el suyo y colisionar con otro.

> **Corrección (etapa 27, 2026-11-09):** el contexto afirmaba una restricción del proyecto sobre dependencias de logging que ningún documento registra (H8); el *Estado* no decía que también reemplaza a 0015 (H1).
