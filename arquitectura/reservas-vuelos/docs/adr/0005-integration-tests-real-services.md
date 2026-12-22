# ADR 0005 — Pruebas de integración contra PostgreSQL, Redis y RabbitMQ reales, separadas de las unitarias

- **Estado:** Aceptada
- **Fecha de la decisión:** 2026-10-27 (PostgreSQL real); ampliada con Redis (2026-11-02) y RabbitMQ (2026-11-04)
- **Redactado:** 2026-11-09 (ADR retrospectivo)
- **Etapa de origen:** 05, 10 y 13–15
- **Documentos:** `README.md` («Pruebas», «PostgreSQL con Docker Desktop»), `docs/24-pipeline-ci.md` §0 y §6, `docs/25-auditoria-pipeline.md`
- **Relacionados:** 0001 (el núcleo se prueba sin Docker), 0002 (esquema que las pruebas validan), 0021 (`AlertRulesPromtoolIT`), 0024 (cómo corren en el CI)
- **Custodia:** perfil Maven `integration` (`pom.xml`, plugin failsafe), `scripts/docker-dev.ps1 Test`, 67 pruebas `*IT` (`PostgresPersistenceIT`, `ObservabilityIT`, `RabbitMessagingIT`, `RedisAirportCacheIT`, `AlertRulesPromtoolIT`…)

## Contexto

Los riesgos reales están en las fronteras: restricciones únicas, bloqueo optimista, outbox transaccional, funciones `plpgsql`, confirmaciones de RabbitMQ y scripts Lua de Redis. Un doble de prueba no los ejerce. Al mismo tiempo, el equipo trabaja en un equipo de escritorio con poca memoria y el desarrollo diario necesita un ciclo rápido sin Docker.

## Decisión

Dos niveles. Las pruebas unitarias (`*Test`, surefire) corren con `./mvnw test` y **no necesitan Docker**. Las de integración (`*IT`, failsafe, perfil `integration`) corren con `./mvnw -Pintegration verify` contra **PostgreSQL 18, Redis 7.4 y RabbitMQ 4.2 reales**. Cada `*IT` usa el servicio indicado por las variables `TEST_DATABASE_URL`, `TEST_REDIS_PORT` y `TEST_BROKER_PORT` si existen (`scripts/docker-dev.ps1 Test` las fija contra los contenedores de Compose); si no existen, levanta el servicio con Testcontainers (`postgres:18-alpine`, `redis:7.4-alpine`, `rabbitmq:4.2-management`).

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Base en memoria (H2) en lugar de PostgreSQL | No registrada como evaluada; hoy es inviable: `V4__durable_messaging.sql` define funciones `plpgsql` (`recover_notification`, `recover_publication`)  | Que se eliminen esas dependencias de PostgreSQL |
| Dobles (mocks) de repositorios y del broker en todos los niveles | No ejercen constraints, bloqueo ni confirmaciones; se usan para el núcleo (0001) pero no para los adaptadores | — |
| Una sola fase (todo con Docker) | Cada ciclo de desarrollo pagaría los ≈ 4 min de la suite completa | Que la suite unitaria dejara de ser rápida |

## Consecuencias

**Mejora**
- Los adaptadores de salida quedan probados contra el servicio real: con los `*IT` la cobertura de líneas sube de **82,1 % a 96,1 %** (ramas de 73,5 % a 82,5 %); `adapter.out.persistence` pasa de 48,2 % a 97,7 % y `adapter.out.messaging` de 37,7 % a 95,1 % (medido con JaCoCo, `docs/24` §6).
- El ciclo diario sigue sin Docker: `./mvnw test` ejecutó 375 pruebas en 1 min 38 s.

**Empeora / deuda y riesgos aceptados**
- La suite completa tarda **≈ 3 min 58 s** medidos (con los servicios ya levantados) y exige Docker; las cuatro imágenes de los `*IT` suman ≈ 1,3 GB según `docker images` (el CI aún no se ejecutó: no es una medida suya).
- `AlertRulesPromtoolIT` se omite sola si no hay Docker (`assumeTrue`): por eso el CI trata cualquier prueba omitida como fallo (`config/test-floors.properties`, `max.skipped=0`, 0024).
- Una cobertura medida solo con unitarios engaña por varias decenas de puntos: la medición válida es la combinada, y solo existe con Docker.

> **Corrección (etapa 27, 2026-11-09):** presentaba como medida del CI una cifra de tamaños de imagen locales (H9); se quitó un argumento sobre `SKIP LOCKED` que no se había comprobado y una consecuencia sin evidencia (H14).
