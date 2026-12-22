# ADR 0017 — Plazo total por petición con presupuesto por tramo

- **Estado:** Aceptada
- **Fecha de la decisión:** 2026-11-07
- **Redactado:** 2026-11-09 (ADR retrospectivo)
- **Etapa de origen:** 16 y 18 (el hallazgo H10 de 17 ajustó el pool de conexiones)
- **Documentos:** `docs/16-resiliencia.md` §6 y §11, `docs/17-auditoria-resiliencia.md`
- **Relacionados:** 0016 (cada llamada consulta este plazo), 0004 (por qué un 503 se puede reintentar sin duplicar), 0012 (`server.shutdown=graceful`)
- **Custodia:** `RequestBudgetTest`, `RequestDeadlineFilterTest`, `PostCatalogBudgetTest`, `RequestBudget` y `RequestDeadlineFilter`

## Contexto

Cada dependencia tenía su timeout, pero **no existía un techo del pedido**: con 8 ciudades en serie y 3 intentos, el peor caso calculado era de **62,4 s** (8 × 7,8 s), y con el pool saturado una petición podía esperar 6 adquisiciones × 3 s (`docs/16` §6.1; son cálculos, no mediciones). Los hilos de una petición lenta se retenían y un cliente no sabía cuánto esperar.

## Decisión

Cada petición recibe un **plazo** al entrar (`RequestDeadlineFilter`): **POST 4 s, PUT 4,5 s, DELETE 2 s, lecturas 3 s** (`reservations.resilience.budget.*`). Las capas lo consultan antes de empezar una llamada y **no inician una si quedan menos de 300 ms**. El tramo del catálogo nunca consume la **reserva de escritura** (1,25 s: 250 ms de espera por conexión más 1 s de transacción). El timeout de lectura de cada intento es `min(2 s, restante − reserva)`. Al agotarse el plazo la respuesta es **503 `PLAZO_AGOTADO`**. Los topes de lectura de base son de 1 s (`jakarta.persistence.query.timeout`, `spring.jdbc.template.query-timeout`) y la espera por una conexión es de 1 s (`DB_CONNECTION_TIMEOUT_MS`, subida de 250 ms tras medir, hallazgo H10).

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Solo timeouts por llamada, sin techo | Se suman: es el riesgo que motivó la decisión | — |
| Un cuarto intento del catálogo | No cabe en el tramo de 2 s | Un tramo mayor o un catálogo más rápido |
| Validar las ciudades en paralelo (hilos virtuales de Java 21) | Es la mejora de mayor efecto, pero exige conocer el API real; queda **fuera** (`docs/16` §10) | Un contrato real del catálogo con consulta por lote |
| Reducir las lecturas duplicadas del PUT | Fuera del alcance acordado | Medir el costo real de las 9 adquisiciones |

## Consecuencias

**Mejora**
- El peor caso de un POST pasa de 62,4 s calculados a un techo observable de **≈ 5 s**: el plazo (4,0 s) más el sobrepaso de la llamada ya iniciada (`docs/16` §11).
- Un cliente recibe 503 con una causa legible (`PLAZO_AGOTADO`) en lugar de esperar indefinidamente; como la creación es idempotente (0004), reintentar es seguro.

**Empeora / deuda y riesgos aceptados**
- **Los plazos no están calibrados**: son valores iniciales, igual que los umbrales de 0016.
- Las granularidades de Spring y Hibernate redondean a segundos: el techo real del POST es ≈ 5,0 s, el del PUT ≈ 5,5 s y el del DELETE ≈ 3,0 s, no los 4,5 / 5,0 / 2,5 s del diseño.
- El PUT hace **9 adquisiciones de conexión** (lee la misma reserva 3 veces): su plazo es 4,5 s y baja a 4,0 s si se eliminan las duplicadas; sigue sin hacerse.
- Las métricas `deadline.exceeded` y `outbox.released` diseñadas **no se implementaron**: el plazo agotado solo se ve en la respuesta 503.
- **Incoherencia conocida:** la reserva de escritura (`RequestBudget.WRITE_RESERVE` = 1,25 s) se calculó con 250 ms de espera por conexión; después la espera por conexión subió a 1 s (`DB_CONNECTION_TIMEOUT_MS`) y la reserva **no se recalculó**.
- Las 8 ciudades en serie siguen siendo el motor del presupuesto: cada ciudad sin caché debe resolverse en ≈ 250 ms de media.
