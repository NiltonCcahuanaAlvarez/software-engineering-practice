# ADR 0016 — Resiliencia por dependencia: circuit breaker, reintento acotado y dato viejo declarados

- **Estado:** Aceptada. **Reemplaza en parte a 0008** (la restricción «sin timeouts ni reintentos» se revierte) y concreta la enmienda de la etapa 16 de 0010
- **Fecha de la decisión:** 2026-11-07
- **Redactado:** 2026-11-09 (ADR retrospectivo)
- **Etapa de origen:** 16 (diseño), 17 (auditoría) y 18 (implementación)
- **Documentos:** `docs/16-resiliencia.md`, `docs/17-auditoria-resiliencia.md`, `docs/18-implementacion-resiliencia.md` · diagramas C4: [docs/28](../28-diagramas-c4.md)
- **Relacionados:** 0008, 0010, 0013 (circuito del broker), 0004 (la creación es idempotente), 0015 (el reintento durable de los mensajes), 0017 (plazo por petición), 0021 (métricas y alertas)
- **Custodia:** `ArchitectureTest` (`resilience_stays_outside_core`, `retries_exist_only_for_the_idempotent_catalog_get`), `CatalogResilienceChainTest`, `CachingAirportCatalogStaleTest`, `ResilienceConfigurationTest`, `ApplicationPropertiesTest` (valores explícitos iguales a los del código)

## Contexto

La única llamada síncrona externa es el catálogo de ciudades; un catálogo lento retenía hilos y cada petición pagaba hasta 3 × (0,5 + 2,0) s por ciudad. Redis falla sobre todo por **lentitud**, no por caída. RabbitMQ no está en la ruta del usuario, pero un broker caído gastaba los intentos de cada mensaje. El diseño había partido de una restricción de la etapa 08 (sin timeouts ni reintentos) y el requerimiento proponía el orden de decoradores caché → circuito → reintento → cliente.

## Decisión

Un **circuit breaker por dependencia donde hay algo útil que proteger**: catálogo, Redis (ligero) y el despachador de RabbitMQ. **No** hay circuito para PostgreSQL, JWKS ni notificaciones (`docs/16` §2). Los **reintentos HTTP en proceso existen solo para el GET idempotente del catálogo** (3 intentos, esperas de 100 ms a 500 ms con jitter 0,5); la entrega de mensajes tiene su propio reintento **durable**, con la base de datos y hasta 5 intentos con backoff (0015), que es otro mecanismo. Ante un fallo técnico del catálogo se responde con **dato viejo**: solo positivos, por instancia, hasta 2 h, nunca ante 401, 403 ni respuestas inválidas, y marcado con `X-Degraded`. Orden implementado: caché → bulkhead → reintento → circuito → recorte por plazo → HTTP. La librería es **Resilience4j en sus módulos núcleo** (`circuitbreaker`, `retry` 2.3.0), cableada de forma explícita en `infrastructure`, sin starter ni anotaciones. Los valores iniciales están en `application.properties`, cada uno con su motivo; **ninguno viene de una medición**.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Circuit breaker en PostgreSQL | Sin *fallback* solo cambiaría un fallo lento por uno rápido; el fallo frecuente es saturación del pool, y abrir rechazaría peticiones a una base sana pero ocupada | Una réplica de lectura o un *fallback* útil |
| Orden del requerimiento (caché → circuito → reintento → cliente) | Con el reintento por dentro el circuito cuenta una salida por llamada lógica y abre más tarde (60 intentos frente a 20 en una caída total); **no se construyó ni se midió** la alternativa (`docs/18` §0) | Una medición que contradiga el razonamiento de `docs/16` §5 |
| Reintentar escrituras en proceso | Una escritura no es idempotente por sí misma; la protección es la clave de 0004 | Un proveedor con idempotencia verificable |
| Servir dato viejo ante 401 o 403 | Enmascara una credencial mal configurada si no hay alerta (`docs/16` §10) | Alerta fiable sobre credenciales |
| Resilience4j con starter y anotaciones | El pom documenta el cableado explícito; permite la regla ArchUnit de que los reintentos viven en un solo adaptador | — |

## Consecuencias

**Mejora**
- Una caída total del catálogo abre el circuito contando **cada intento real** y después falla rápido sin llamar (`CatalogResilienceChainTest.totalOutageOpensTheCircuitCountingEveryRealAttemptThenFailsFastWithoutCalling`); una ciudad inexistente o una credencial mala **no** lo abren (`aMissingCityOrBadCredentialNeverOpensTheCircuit`).
- La biblioteca de reintentos solo puede usarse en el adaptador del GET del catálogo (`ArchitectureTest.retries_exist_only_for_the_idempotent_catalog_get`). La regla restringe **una dependencia**, no el comportamiento: una escritura reintentada con código propio no la dispara.
- Un circuito abierto o un dato viejo es visible: `reservations.circuit.state`, `reservations.catalog.fallback{reason}` y la cabecera `X-Degraded`.

**Empeora / deuda y riesgos aceptados**
- **Ninguno de los umbrales está calibrado** (ventana de 10 llamadas, 50 %, abierto 30 s…): son valores iniciales a medir (comentario «NINGUNO viene de una medición real» del bloque `reservations.resilience.*` de `application.properties`).
- El dato viejo es **por instancia**: tras un reinicio empieza vacío.
- Los errores aleatorios cuentan crudos por intento (5 % por intento, no 0,01 %): sigue muy por debajo del umbral del 50 %.
- La plaza del bulkhead se retiene durante la espera entre intentos (≤ 300 ms).
- La validación de ciudades sigue siendo secuencial (8 ciudades en serie): paralelizarla queda pendiente por exigir conocer el API real.

> **Corrección (etapa 27, 2026-11-09):** decía que los reintentos existían solo para el catálogo y que la regla ArchUnit impedía «por construcción» reintentar escrituras; omitía el reintento durable de 0015 y sobreestimaba lo que comprueba la regla (H5). También citaba números de línea de `application.properties` que habían cambiado (H15).
