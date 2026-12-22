# ADR 0002 — Modelo relacional normalizado en PostgreSQL con Flyway y `ddl-auto=validate`

- **Estado:** Aceptada
- **Fecha de la decisión:** 2026-10-27
- **Redactado:** 2026-11-09 (ADR retrospectivo)
- **Etapa de origen:** 04 y 05; el DDL de partida lo aportó el requerimiento
- **Documentos:** `docs/05-alineacion-dominio-persistencia.md`, `README.md` («Migraciones y diferencias con el DDL adjunto», «Dominio y relaciones») · diagramas C4: [docs/28](../28-diagramas-c4.md)
- **Relacionados:** 0003 (la columna `version`), 0004 (la restricción de idempotencia), 0005 (cómo se prueba), 0012 (V3), 0013 y 0015 (V2 y V4)
- **Custodia:** `src/main/resources/db/migration/V1…V4`, `spring.jpa.hibernate.ddl-auto=validate` (`application.properties`), `PostgresPersistenceIT`

## Contexto

El requerimiento entregó un DDL en tercera forma normal con siete tablas. Ese DDL no traía moneda ni control de concurrencia, aunque la tarea los pedía. Había que persistir en PostgreSQL sin gastar en un servicio administrado (se usa PostgreSQL en Docker, `compose.yaml`), con un esquema que evolucionara de forma controlada y sin que la aplicación arrancara contra un esquema distinto del que sus entidades esperan.

## Decisión

El esquema es de **tres formas normales** y se versiona con **Flyway**: `V1` reproduce las siete tablas del DDL (`usuario`, `pasajero`, `segmento`, `itinerario`, `itinerario_segmento`, `reserva`, `reserva_pasajero`); `V2` añade `itinerario.moneda`, `reserva.estado`, `reserva.version` y la outbox. Hibernate **no genera ni modifica el esquema**: `ddl-auto=validate`. Las migraciones aplicadas no se modifican; cada cambio es una migración nueva (V3 y V4 llegaron después sin tocar V1 ni V2). Los identificadores son `BIGINT GENERATED ALWAYS AS IDENTITY`; la cancelación es lógica (`estado`), sin borrado físico. Las fechas de los segmentos son `TIMESTAMP` sin zona con convención **UTC**.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Esquema generado por Hibernate (`ddl-auto=update`/`create`) | No hay historial ni revisión de cambios; un cambio de entidad alteraría la base sin que nadie lo vea (no se registró una comparación formal) | Un prototipo desechable sin datos que conservar |
| `baseline-on-migrate` automático sobre una base existente | Dar por bueno un esquema desconocido: se exige revisarlo y fijar la línea base a mano (`README.md`) | Una migración controlada desde una base heredada |
| Moneda por defecto en `V2` para los itinerarios existentes | Inventar un dato de negocio: `V2` **falla** antes que asignar una moneda (`V2…sql`: la columna `moneda` es `NOT NULL` sin valor por omisión) | Que exista una regla de negocio para la moneda histórica |
| Base en memoria (H2) para las pruebas | No ejecuta las funciones `plpgsql` de `V4`; ver 0005 | — |

## Consecuencias

**Mejora**
- El arranque **falla** si el esquema y las entidades divergen (`validate`); lo ejercita cada prueba de integración.
- Todo cambio de esquema es una migración versionada y revisable: cuatro hasta hoy (`V1`-`V4`).

**Empeora / deuda y riesgos aceptados**
- Flyway 11.7.2 declara compatibilidad probada hasta PostgreSQL 17 y la base es la 18: el aviso `Flyway upgrade recommended` aparece en cada arranque (visible en el log); las migraciones funcionan, pero el soporte no está probado oficialmente.
- Las fechas sin zona dependen de una convención: los productores de datos maestros deben escribir UTC. Una prueba (`PostgresPersistenceIT.timestampWithoutZonePreservesClockTimeOnReadAndWrite`) verifica la lectura y la escritura exactas, pero nada impide que un tercero cargue horas locales.
- Un cambio de esquema exige coordinar migración y código: Flyway corre al arrancar la aplicación, así que una migración lenta retrasa el arranque (el `HEALTHCHECK` de la imagen lo tolera con 180 s, 0022).
- `V2` no migra datos previos: una base con itinerarios anteriores necesita una migración manual de moneda.

> **Corrección (etapa 27, 2026-11-09):** citaba números de línea que envejecen (H15).
