# ADR 0007 — Listado de reservas paginado por cursor sobre el identificador

- **Estado:** Aceptada
- **Fecha de la decisión:** 2026-11-01
- **Redactado:** 2026-11-09 (ADR retrospectivo)
- **Etapa de origen:** 07
- **Documentos:** `README.md` («API implementada», «Volumen y consultas»)
- **Relacionados:** 0001 (la aplicación no importa `Page` de Spring), 0003 (el ETag cubre el listado), 0012 (el cursor debe coincidir con el filtro de propietario)
- **Custodia:** `ListReservationsServiceTest` (`rejectsMalformedAndIncompatibleCursorsBeforeQuerying`, `emptyAndFinalPagesHaveNoCursor`), `ReservationCursor`, `ReservationQuery` (límite 1..100)

## Contexto

El listado de reservas puede crecer sin cota. Los puertos no pueden exponer `findAll()` ni tipos de Spring Data (`ArchitectureTest.application_is_pure`, 0001). Los consumidores necesitan recorrer el listado mientras se crean reservas nuevas.

## Decisión

El listado pagina **por identificador ascendente con un cursor codificado**: Base64 URL de `v1|<id>|<filtros>`, sin firma (`ReservationCursor`). Cada página obtiene como máximo `limite + 1` IDs (límite entre 1 y 100) y después carga las asociaciones; no pagina un `join fetch` de colecciones. Cada página se lee en una transacción de lectura `REPEATABLE_READ` (`ReservationQueryPersistenceAdapter`). El cursor está **ligado a los filtros y al límite**: un cursor inválido o incompatible produce 400. La respuesta lleva `items` y `siguienteCursor`.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Paginación por desplazamiento (`offset`/`Page`) | Spring Data `Page` está prohibido en `application` por regla ArchUnit; no se registró una comparación de costo | Que los clientes necesiten «ir a la página N» o un total |
| Cursor sobre una fecha o varios campos | No evaluado; el orden estable por ID es el de alta ascendente | Un criterio de orden distinto del orden de creación |
| Instantánea entre páginas | No se conserva: no hay estado del servidor por cliente | Un requisito de consistencia exacta entre páginas |

## Consecuencias

**Mejora**
- Cada página lee como máximo 101 identificadores (`ReservationQueryPersistenceAdapter.findAfter` rechaza más) y carga las asociaciones por lote (`default_batch_fetch_size=32`, `application.properties`); el costo real por página no se midió.
- Una reserva creada durante el recorrido no duplica filas ya servidas: el cursor es `id > último`.
- Un cursor de otro usuario no puede producir un listado ajeno: debe coincidir con el filtro de propietario (0012).

**Empeora / deuda y riesgos aceptados**
- No hay total ni acceso por número de página; el cursor **no es una instantánea**: una reserva cancelada entre páginas puede cambiar lo que se ve.
- El cursor se puede leer y fabricar (es Base64 de `v1|id|filtros`, sin firma): no es una credencial y su protección es que debe coincidir con los filtros y con el propietario, no el secreto. Un cursor con un ID válido pero inventado se acepta si cuadra con el filtro.
- **No garantiza no saltar filas** *(razonamiento, no reproducido)*: un identificador `IDENTITY` se asigna antes de confirmar la transacción, así que una fila con un id menor que el cursor puede confirmarse después y no aparecer en ese recorrido.
- Solo se ordena por identificador ascendente.
- El pool de conexiones (20 por omisión) es una base configurable, no una garantía de rendimiento para 100 000 registros (`README.md`, `application.properties`).

> **Corrección (etapa 27, 2026-11-09):** decía que el listado «no duplica ni salta filas»; la segunda mitad no está garantizada (H7). Se sustituyó además «costo por página acotado», que no estaba medido, por el tope verificable de 101 identificadores (H14).
