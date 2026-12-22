# Registros de decisiones de arquitectura (ADR)

Un ADR es un documento corto e inmutable que registra **una** decisión arquitectónica: por qué se adoptó o se descartó algo, qué mejoró y qué deudas y riesgos se aceptaron a cambio. Vive junto al código para que el «por qué» no se pierda. Lo que cambia la forma del sistema, es caro de revertir o provoca la pregunta «¿por qué así?» lleva ADR; un valor calibrable o un detalle de implementación no.

## Formato

Michael Nygard, con metadatos. Cada ADR tiene **Título**, **Contexto** (el problema y las fuerzas de ese momento, no la solución), **Decisión** (en presente, con una tabla de *alternativas descartadas*: por qué se dejaron y qué las volvería a poner sobre la mesa) y **Consecuencias** (lo que mejoró y lo que empeoró, cada una con el archivo, la prueba o la métrica que la respalda). Antes de las secciones, una lista de metadatos: **Estado**, **Fecha de la decisión**, **Redactado**, **Etapa de origen**, **Documentos**, **Relacionados** y **Custodia** (la prueba o el archivo que sostiene la decisión).

## Convenciones

- **Nombre de archivo:** `NNNN-slug-descriptivo.md` (cuatro dígitos, slug en inglés como los ADR 0010, 0012 y 0015).
- **Numeración.** Los ADR 0010, 0012 y 0015 ya existían y llevan el **número de la etapa que los originó**; no se renombran. `0001`–`0005` son las decisiones fundacionales (etapas 02–05). `0006`, `0007`, `0008` y `0013` coinciden con su etapa. Desde `0016` **el número es el siguiente libre en el orden en que se redactó, y ya no equivale al etapa** (0018 viene de la etapa 19; 0026 y 0027 se escribieron en la etapa 27). Cada ADR dice su etapa de origen en los metadatos. Los huecos no son ADR perdidos: ver «Números sin ADR».
- **Inmutabilidad.** Un ADR no se borra ni se reescribe. Si una decisión cambia, se crea uno nuevo que la reemplaza y en el anterior solo se actualiza el **Estado** y se agrega el enlace. Así quedaron 0010, 0012 y 0015.
  - *Excepción justificada:* los ADR 0001–0008, 0013 y 0016–0025 se redactaron el 2026-11-09, no se habían publicado fuera del árbol de trabajo y **el repositorio no tiene git**, así que no hay historial que conserve el texto anterior. Los errores que encontró la auditoría de `docs/27` se corrigieron **en el lugar**, y cada ADR corregido termina con una nota fechada «Corrección (etapa 27)» que dice qué decía antes.
- **ADR retrospectivos.** Los ADR 0001–0008, 0013 y 0016–0025 se **redactaron el 2026-11-09** reconstruyéndolos del código y de los documentos de diseño; llevan *Fecha de la decisión* y *Redactado*. Donde no quedó registro de que una alternativa se evaluara, el ADR lo dice en lugar de inventar un motivo.
- **Etapas.** La convención pide enlazar el archivo de la etapa de origen, pero las etapas **no están en este repositorio** (no existe `docs/etapas/`): **no se puede cumplir**. El ADR cita el número de la etapa y los documentos de diseño (`docs/NN-…`) que sí existen.
- **Estados.** Para los ADR con el formato completo: *Aceptada*, *Aceptada; parcialmente reemplazada por NNNN* y *Reemplazada por NNNN*. Los ADR 0010, 0012 y 0015 conservan su vocabulario original («implementado…») y solo se les añade el enlace al ADR que los reemplaza en parte.
- **ADR anteriores al formato.** 0010, 0012 y 0015 no tienen «Consecuencias» ni «Alternativas descartadas» estructuradas, mezclan contexto y decisión y agrupan varias decisiones cada uno (0012: recurso protegido por JWT, propiedad, permisos de pasajeros, auditoría, perfiles y límites de recursos; 0015: transporte, reintentos y DLQ, inbox, recuperación y retención). No se reescriben; **una decisión nueva sobre esos temas va en un ADR nuevo** (como 0026 y 0027). `AdrFilesTest` los exceptúa del formato.
- **Sin datos sensibles.** Ningún ADR lleva credenciales ni valores de secretos; los valores de desarrollo se nombran como tales.
- **Verificación.** `AdrFilesTest` comprueba que cada ADR tenga las secciones, que figure en este índice, que su *Estado* y el índice citen los mismos reemplazos, que sus enlaces a otros ADR existan, que no cite números de línea y que no lleve nada con forma de secreto. [docs/27](../27-auditoria-adr.md) contrasta los ADR con el código.

## Índice

| ADR | Decisión | Estado | Fecha | Etapa |
| --- | --- | --- | --- | --- |
| [0001](0001-hexagonal-architecture-single-module.md) | Arquitectura hexagonal en un solo módulo, custodiada por ArchUnit | Aceptada | 2026-10-27 | 02, 03 |
| [0002](0002-normalized-relational-model-flyway.md) | Modelo relacional normalizado en PostgreSQL con Flyway y `ddl-auto=validate` | Aceptada | 2026-10-27 | 04, 05 |
| [0003](0003-optimistic-locking-etag-if-match.md) | Concurrencia optimista (`@Version`) expuesta como `ETag` / `If-Match` con 409 | Aceptada | 2026-10-27 / 11-01 | 04, 05, 07 |
| [0004](0004-idempotent-create-per-user-key.md) | Creación idempotente: clave del cliente única por usuario, con reproducción | Aceptada | 2026-10-27 → 11-07 | 05, 12, 17 |
| [0005](0005-integration-tests-real-services.md) | Pruebas de integración contra PostgreSQL, Redis y RabbitMQ reales | Aceptada | 2026-10-27 | 05, 10, 13–15 |
| [0006](0006-openapi-contract-generated-and-versioned.md) | Contrato OpenAPI generado desde el código, versionado y comparado | Aceptada | 2026-11-01 | 06, 07 |
| [0007](0007-cursor-pagination-by-id.md) | Listado paginado por cursor sobre el identificador | Aceptada | 2026-11-01 | 07 |
| [0008](0008-external-airport-catalog-adapter.md) | Catálogo externo de ciudades como adaptador con fallos clasificados | Aceptada; parcialmente reemplazada por 0010 y 0016 | 2026-11-02 | 08 |
| [0010](0010-cache-public-data-only.md) | Caché de existencia de aeropuertos y lecturas condicionales | Implementado; parcialmente reemplazado por 0016 | 2026-11-02 | 09, 10 |
| [0012](0012-jwt-ownership-and-security-boundaries.md) | JWT, propiedad de reservas y límites de seguridad | Implementado; parcialmente reemplazado por 0016, 0018, 0020, 0023 y 0026 | 2026-11-03 | 12 |
| [0013](0013-rabbitmq-events-with-transactional-outbox.md) | Eventos sobre RabbitMQ con outbox transaccional en PostgreSQL | Aceptada; parcialmente reemplazada por 0015 | 2026-11-04 | 13, 14 |
| [0015](0015-durable-messaging.md) | Mensajería durable, recuperación y consumidor de referencia | Implementado; parcialmente reemplazado por 0018; integración con proveedor real pendiente | 2026-11-04 | 15 |
| [0016](0016-resilience-per-dependency-circuit-breaker-retry-fallback.md) | Resiliencia por dependencia: circuit breaker, reintento acotado y dato viejo | Aceptada; reemplaza en parte a 0008 y concreta la enmienda de 0010 | 2026-11-07 | 16, 17, 18 |
| [0017](0017-request-deadline-budget.md) | Plazo total por petición con presupuesto por tramo | Aceptada | 2026-11-07 | 16, 18 |
| [0018](0018-structured-ecs-logging-with-correlation.md) | Logging estructurado ECS y correlación por petición | Aceptada; reemplaza en parte a 0012 y 0015 | 2026-11-07 | 19, 20, 21 |
| [0019](0019-no-distributed-tracing-yet.md) | No adoptar trazas distribuidas todavía | Aceptada (no adopción) | 2026-11-07 | 19 |
| [0020](0020-separate-management-port.md) | Puerto de gestión separado, protegido por la red | Aceptada; reemplaza en parte a 0012 | 2026-11-07 | 19–21 |
| [0021](0021-prometheus-metrics-and-alerts-as-code.md) | Métricas con Prometheus y alertas como código verificadas con `promtool` | Aceptada | 2026-11-07 | 16, 19, 21 |
| [0022](0022-multistage-hardened-container-image.md) | Imagen multietapa, sin privilegios, con bases fijadas por digest | Aceptada | 2026-11-09 | 22, 23 |
| [0023](0023-image-born-as-prod-fail-closed.md) | La imagen nace como `prod`: olvidar la configuración es un error de arranque | Aceptada | 2026-11-09 | 23 |
| [0024](0024-ci-gates-in-repository-publish-only-after-tests.md) | CI con gates en el repositorio y publicación solo tras probar el mismo commit | Aceptada; nunca ejecutada en GitHub | 2026-11-09 | 24, 25 |
| [0025](0025-dependency-scanning-osv-on-sbom-plus-weekly-trivy.md) | Escaneo de dependencias: OSV sobre el SBOM y Trivy semanal sobre la imagen | Aceptada | 2026-11-09 | 24, 25 |
| [0026](0026-actor-reference-keyed-hmac.md) | Referencia de actor en logs y límites: HMAC-SHA-256 con clave de configuración | Aceptada; reemplaza en parte a 0012 | 2026-11-07 | 19, 20, 21 |
| [0027](0027-strict-json-and-error-detail-hiding.md) | Parseo JSON estricto y errores sin mensajes internos | Aceptada | 2026-11-01 | 07 |

**Números sin ADR:** `0009` y `0011` (la etapa 09 forma parte de 0010 y no hay un documento de la etapa 11 en el repositorio), `0014` (es una revisión, `docs/14`; sus decisiones están en 0013 y 0015) y `0028` en adelante (aún no usados). Las tablas de alternativas de todos los ADR nuevos están reunidas en [alternativas-descartadas.md](alternativas-descartadas.md).

## Inventario de decisiones

| Decisión | ¿Lleva ADR? | Número | Etapa y documentos de origen | Motivo si no lleva |
| --- | --- | --- | --- | --- |
| Arquitectura hexagonal, un solo módulo | Sí | 0001 | 02, 03, 07; `README.md`, `docs/07` | — |
| Modelo 3FN, Flyway, `ddl-auto=validate` | Sí | 0002 | 04, 05; `docs/05`, `README.md` | — |
| Locking optimista expuesto como ETag/If-Match | Sí | 0003 | 04, 05, 07; `docs/07` | — |
| Idempotencia de la creación | Sí | 0004 | 05, 12, 17; `README.md`, `docs/17` | — |
| Pruebas de integración con servicios reales | Sí | 0005 | 05, 10, 13–15; `README.md` | — |
| Contrato OpenAPI generado y versionado | Sí | 0006 | 06, 07; `docs/07` | — |
| Paginación por cursor | Sí | 0007 | 07; `README.md` | — |
| Adaptador del catálogo externo | Sí | 0008 | 08; `docs/08` | — |
| Caché de existencia de aeropuertos (Redis opcional con respaldo en memoria) | Sí | 0010 (existente) | 09, 10; `docs/10` | — |
| Autenticación, propiedad y datos sensibles | Sí | 0012 (existente) | 12; `docs/12` | — |
| RabbitMQ con outbox | Sí | 0013 | 13, 14; `docs/13`, `docs/14` | — |
| Garantías de entrega y recuperación | Sí | 0015 (existente) | 15 | — |
| Resiliencia por dependencia | Sí | 0016 | 16–18; `docs/16`–`18` | — |
| Plazo total por petición | Sí | 0017 | 16, 18; `docs/16` §6 | — |
| Logging ECS y correlación | Sí | 0018 | 19–21; `docs/19`–`21` | — |
| Sin trazas distribuidas (todavía) | Sí | 0019 | 19; `docs/19` §5 | — |
| Puerto de gestión separado | Sí | 0020 | 19–21; `docs/19` §7.1 | — |
| Métricas y alertas como código | Sí | 0021 | 16, 19, 21; `docs/ops/` | — |
| Imagen multietapa endurecida | Sí | 0022 | 22, 23; `docs/22`, `docs/23` | — |
| La imagen nace como `prod` | Sí | 0023 | 23; `docs/23` H3 | — |
| Pipeline de CI y publicación | Sí | 0024 | 24, 25; `docs/24`, `docs/25` | — |
| Escaneo de dependencias | Sí | 0025 | 24, 25; `docs/24` §7 | — |
| Referencia de actor con HMAC y clave | Sí | 0026 | 19–21; `docs/19` §3.3 | — |
| Parseo JSON estricto y errores sin detalle | Sí | 0027 | 07; `docs/07` | — |
| Errores como `ProblemDetail` con campo `codigo` | No | — | 07; `docs/07` | Detalle de implementación: usa el soporte estándar de Spring (RFC 9457). El 409 va en 0003 y los códigos en el contrato (0006) |
| Apagado ordenado (`server.shutdown=graceful`, 15 s) | No | — | 17; `docs/17` | Configuración de una línea; su motivo está en la enmienda de 0012 y en 0017 |
| Tamaño del pool de conexiones y esperas de base de datos | No | — | 17 (H10); `application.properties` | Valores calibrables y medidos, con su motivo junto a cada propiedad |
| Hilos virtuales de Java 21 | No | — | `docs/16` §6 | **No se adoptaron**: no hay decisión tomada, solo una mejora propuesta (validar ciudades en paralelo, 0017) |
| Registro GHCR y etiquetado `sha-<commit>` / `X.Y.Z` | No | — | 24; `docs/24` §5 | Reversible cambiando parámetros del workflow; documentado en `docs/24`, citado en 0024 |
| Perfiles opt-in de Compose (`messaging`, `cache`, `catalog`, `observability`, `app`, `full`) | No | — | 05, 13, 19, 22; `docs/22` §5 | Mecanismo de desarrollo local sin efecto en producción |
| Dependabot semanal | No | — | 23, 24; `.github/dependabot.yml` | Herramienta reemplazable; citada en 0022 y 0025 |
| Configuración solo por variables de entorno (la aplicación no lee un `.env`) | No | — | 22; `docs/22` §0 | Es la convención de Spring Boot, no una elección con alternativa; citada en 0023 |
| Cifrado de los campos de pasajero en reposo | No | — | 12; `docs/adr/0012` | **No está decidido**: es un riesgo abierto de 0012, no una decisión |
| Emisor de identidad y proveedor de notificaciones reales | No | — | 12, 15 | **No están decididos**: pendientes en 0012 y 0015 |

## Relaciones entre ADR

**Se complementan:** 0001 con 0010, 0012, 0013, 0016 y 0018 (cada uno añade un adaptador o una regla ArchUnit); 0002 con 0003 y 0004 (la columna `version` y la restricción de idempotencia); 0003 con 0004 (los dos motivos de 409) y con 0027 (el 400 por cuerpo inválido); 0005 con 0021 y 0024 (qué pruebas corren y dónde); 0006 con 0003, 0012 y 0027 (cabeceras del contrato, acceso a la documentación y tipos de los campos); 0013 con 0015 (transporte y garantías); 0016 con 0017 (cada llamada consulta el plazo) y con 0015 (reintento HTTP en proceso frente a reintento durable de mensajes); 0018 con 0019, 0021 y 0026 (correlación, trazas, métricas y referencia de actor); 0020 con 0021 (el puerto por el que Prometheus recolecta); 0022 con 0023; 0024 con 0025.

**Reemplazos parciales (cambia el estado del anterior):**
- **0008** → reemplazada en parte por **0010** (de «remoto primero» a «caché primero») y por **0016** (se revierte «sin timeouts ni reintentos»).
- **0010** → parcialmente reemplazado por **0016** (copia local con Redis caído y dato viejo; ya enmendado en el propio 0010). *Estado actualizado.*
- **0012** → parcialmente reemplazado por **0016** (timeouts y reintentos), **0018** («requestId generado por el servidor» pasa a «el del cliente si es un UUID canónico»), **0020** (acceso a Actuator y salud mínima en el puerto de la API), **0026** (la referencia de actor deja de ser un SHA-256) y **0023** (la lista de exigencias de `prod` creció). *Estado actualizado.* Su propia enmienda de la etapa 17 ya recoge la reproducción de 0004.
- **0013** → parcialmente reemplazada por **0015** (el dead-lettering nativo tras cinco redeliveries se sustituye por dead letters publicados desde la outbox).
- **0015** → parcialmente reemplazado por **0018**: el `correlationId` del evento deja de ser el id del evento y pasa a ser el de la petición cuando existe (`ReservationPersistenceAdapter`). *Estado actualizado en la etapa 27; antes este índice decía que 0015 no cambiaba, y era falso.*

**Sin cambio de estado:** 0001–0007, 0016–0017, 0019, 0021–0022, 0024–0025 y 0027 respecto de los demás.

**Verificación de contradicciones:** la auditoría de [docs/27](../27-auditoria-adr.md) comparó los 22 ADR entre sí y con el código. Encontró las contradicciones de 0015 y 0012 y 16 hallazgos en total; las correcciones están aplicadas (ver §8 de ese documento). **Alternativas sin evaluación registrada:** 10 filas de [alternativas-descartadas.md](alternativas-descartadas.md) dicen «no se evaluó formalmente» o «no se registró»; se dejaron así a propósito, porque no se inventó un motivo que no existe.
