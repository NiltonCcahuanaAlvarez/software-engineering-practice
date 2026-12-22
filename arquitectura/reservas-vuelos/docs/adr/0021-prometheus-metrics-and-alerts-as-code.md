# ADR 0021 — Métricas con Micrometer y Prometheus, y alertas como código verificadas con `promtool`

- **Estado:** Aceptada
- **Fecha de la decisión:** 2026-11-07
- **Redactado:** 2026-11-09 (ADR retrospectivo)
- **Etapa de origen:** 16, 19 y 21
- **Documentos:** `docs/19-observabilidad.md` §4 y §6, `docs/21-implementacion-observabilidad.md`, `docs/ops/resilience-alerts.yml`, `docs/ops/observability-alerts.yml`
- **Relacionados:** 0016 (las 11 alertas de resiliencia), 0018 (nombres de eventos), 0019 (las métricas por tramo sustituyen a las trazas), 0020 (puerto de recolección), 0005 (la prueba con `promtool` necesita Docker)
- **Custodia:** `AlertRulesTest`, `AlertRulesPromtoolIT` (corre `promtool` con las pruebas de `ops/prometheus/tests/alerts.test.yml`), `EveryCustomMetricHasAConsumerTest`, `ObservabilityFilesTest`

## Contexto

Había métricas dispersas y 11 alertas de resiliencia sin pruebas. Una alerta escrita a mano falla en silencio: una expresión que no coincide con ninguna serie nunca dispara, y un contador que nace en 1 no genera `increase` en su primer valor. Una métrica que nadie consume es costo de cardinalidad sin valor. No hay presupuesto para un servicio de observabilidad pagado y el equipo de desarrollo tiene poca memoria.

## Decisión

Micrometer con el registro de **Prometheus** (`micrometer-registry-prometheus`), con etiquetas de cardinalidad **acotada** y sin datos personales. Las alertas son **código versionado**: 23 reglas en dos archivos (`docs/ops/resilience-alerts.yml`, 11; `docs/ops/observability-alerts.yml`, 12) y **nueve** de ellas (las que miran contadores, como `ErrorInterno500` o `ConsumidorFallando`) usan una expresión que también detecta una serie recién creada, `(increase(x[w]) > 0) or (x > 0 unless x offset w)`; las otras 14 usan otras formas (por ejemplo `InstanciaCaida`: `up{job="reservations"} == 0`). Se verifican en **dos niveles**: sintaxis y contenido en una prueba unitaria, y **comportamiento** con `promtool` dentro de una prueba de integración. Cada métrica propia debe tener al menos un consumidor (una regla de `docs/ops`, un panel de `ops/grafana` o una excepción con motivo). La observación local es **opt-in** (`docker compose --profile observability`: Prometheus v3.0.1 y Grafana 11.4.0, el tablero en `ops/grafana/dashboards/reservations.json`).

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Reglas definidas en la interfaz de Grafana (*Grafana-managed*) | No quedan en el repositorio ni en una revisión | Un equipo que prefiera editar en la interfaz y acepte perder el historial |
| Servicio de APM pagado | Sin presupuesto (restricción del contexto) | Un presupuesto o una necesidad de trazas (0019) |
| Alertas sin pruebas | Una regla que nunca coincide da una falsa sensación de cobertura | — |
| Perfil de observabilidad siempre activo | Consume memoria (≈ 0,5-0,8 GB estimados, no medidos) en un equipo con poca | Un entorno con recursos holgados |

## Consecuencias

**Mejora**
- Un cambio de una regla de alerta pasa por revisión y por una prueba que **ejecuta `promtool`** (`AlertRulesPromtoolIT`).
- Una métrica huérfana rompe el build (`EveryCustomMetricHasAConsumerTest`).
- Comprobado en Grafana (Alerting → Data source-managed): se listan las 23 reglas y `InstanciaCaida` se dispara al apagar la app y se limpia al volver.

**Empeora / deuda y riesgos aceptados**
- **No hay Alertmanager ni canal de notificación** en `compose.yaml`: las alertas se ven en Prometheus y Grafana, pero **nadie recibe un aviso**.
- **Los umbrales son valores iniciales**, no calibrados (0016, 0017).
- La prueba con `promtool` exige Docker y se **omite sola** si falta (`assumeTrue`), salvo que el CI exija cero omitidas (0024).
- Cada métrica nueva exige decidir su consumidor y su cardinalidad; el catálogo de etiquetas es cerrado y hay que mantenerlo.

> **Corrección (etapa 27, 2026-11-09):** decía que las 23 reglas usaban la expresión que detecta una serie recién creada; la usan 9 (H4).
