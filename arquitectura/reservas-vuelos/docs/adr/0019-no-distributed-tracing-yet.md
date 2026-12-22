# ADR 0019 — No adoptar trazas distribuidas todavía; el `correlationId` cose la petición

- **Estado:** Aceptada (decisión de **no** adoptar, con condiciones de revisión)
- **Fecha de la decisión:** 2026-11-07
- **Redactado:** 2026-11-09 (ADR retrospectivo)
- **Etapa de origen:** 19
- **Documentos:** `docs/19-observabilidad.md` §5 (decisión, disparadores y «cómo se hace cuando llegue»)
- **Relacionados:** 0018 (el `correlationId` es la alternativa adoptada), 0021 (las métricas por tramo responden lo que daría una traza), 0013 (si el consumidor se vuelve un servicio aparte cambia la decisión)
- **Custodia:** ninguna prueba (no hay nada que custodiar); la revisión depende de los disparadores de abajo

## Contexto

La etapa 19 pedía logs, métricas **y trazas**. El sistema es **un solo proceso desplegable**: el camino de una petición es una pila de llamadas dentro de la misma JVM. Hay una dependencia remota síncrona (el catálogo, de un tercero que no emite spans) y un broker asíncrono. El equipo de desarrollo dispone de ≈ 2,4 GB de memoria libre (`docs/18` §6.4) y operar una pieza más (un backend de trazas) tiene un costo real.

## Decisión

No se incorporan trazas distribuidas (ni Micrometer Tracing, ni el puente OpenTelemetry, ni un backend como Tempo o Jaeger). La correlación entre petición, evento, publicación y consumo la da el `correlationId` (0018), y el desglose de latencia lo dan las métricas `reservations.request.stage` y `reservations.catalog.calls`. El formato ECS ya reserva `trace.id` y `span.id`: si se adoptan trazas, los logs las enlazan **sin cambiar el esquema**.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Micrometer Tracing + OpenTelemetry + Tempo/Jaeger desde ya | Una pieza más que operar sin pregunta que responder; una traza que cruza al catálogo termina en un tramo opaco | Cualquiera de los disparadores de abajo |
| Trazas solo dentro de la JVM | Duplicaría lo que ya dan las métricas por tramo | — |

**Disparadores de revisión** (cualquiera basta, `docs/19` §5.2): el consumidor de mensajes pasa a **otro servicio desplegable**; el catálogo pasa a ser un servicio propio que emita spans; una pregunta de latencia por petición que las métricas por tramo no respondan se repite en un incidente; hay más de ≈ 3 servicios propios en la ruta de una petición.

## Consecuencias

**Mejora**
- El `pom.xml` no tiene Micrometer Tracing, OpenTelemetry ni Zipkin (`grep -ci tracing pom.xml` → 0) y `compose.yaml` no incluye un backend de trazas.
- Una pregunta como «¿en qué tramo del POST se fue el tiempo?» se responde con `reservations.request.stage` y se puede alertar (una traza no se alerta).

**Empeora / deuda y riesgos aceptados**
- **No se puede ver el detalle de una petición concreta** (por ejemplo, un POST de 3,8 s: qué esperó): solo agregados por tramo.
- Si el consumidor se separa del proceso, se pierde la vista de latencia entre publicar y consumir como un solo tramo (el `correlationId` sigue sirviendo).
- La decisión es fácil de revertir en el código (los logs ya reservan los campos) pero exige **diseñar el punto de enganche cuando llegue**: `docs/19` §5.3 lo describe y **no se probó**.

> **Corrección (etapa 27, 2026-11-09):** la primera consecuencia era trivial y no verificable; se sustituyó por una comprobación concreta (H14).
