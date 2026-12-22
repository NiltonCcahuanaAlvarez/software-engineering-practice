# ADR 0006 — Contrato OpenAPI generado desde el código, versionado y comparado en las pruebas

- **Estado:** Aceptada
- **Fecha de la decisión:** 2026-11-01
- **Redactado:** 2026-11-09 (ADR retrospectivo)
- **Etapa de origen:** 06 y 07
- **Documentos:** `README.md` («API implementada — etapa 07»), `docs/07-adaptador-http.md`, `docs/api/openapi.yaml` (versión 1.4.0)
- **Relacionados:** 0003 (cabeceras `ETag`/`If-Match` que cambiaron el contrato), 0012 (quién puede ver la documentación), 0024 (el CI lo hace visible)
- **Custodia:** `PostgresPersistenceIT.runtimeOpenApiMatchesVersionedContractAndSwaggerIsAvailable`, `LocalDocumentationSecurityTest`, `ProductionDocumentationSecurityTest`

## Contexto

Los consumidores de la API (socios, clientes) leen un documento, no el código. Un contrato escrito a mano se desfasa del código sin que nada lo avise; un contrato solo generado desaparece del repositorio y no se puede revisar en un pull request. El contrato ya cambió de forma incompatible entre etapas (1.0.0 → 1.1.0 al sustituir `revisionEsperada` por `If-Match`).

## Decisión

El contrato se **genera desde el código** con springdoc (`springdoc-openapi-starter-webmvc-ui` 2.8.17, OpenAPI 3.0.3, claves ordenadas) y se **versiona** en `docs/api/openapi.yaml`, que el `pom.xml` copia al classpath como `/contracts/openapi.yaml`. Una prueba de integración exige que el documento del runtime (`/v3/api-docs`) sea **igual** al archivo versionado (igualdad de árboles JSON; solo se ignora el orden de las propiedades) y deja el documento generado en `target/generated-openapi.yaml` para regenerar el archivo. La documentación no es pública: exige el scope `operations:read`, salvo en el perfil `local`; en `prod` se apaga con `API_DOCS_ENABLED=false` por omisión.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Contrato primero (escribir el YAML y generar el código) | No hay una evaluación registrada; la generación desde el código mantiene una sola fuente | Varios equipos que necesiten acordar el contrato antes de escribir código |
| No versionar el YAML (solo generarlo en ejecución) | Los socios leen el archivo y el cambio de contrato no se vería en una revisión | — |
| Documentación abierta en todos los perfiles | Expone la superficie completa de la API (0012) | — |

## Consecuencias

**Mejora**
- Un cambio de API que no actualice el YAML **rompe una prueba**: el documento generado y el versionado dejan de coincidir.
- El cambio de contrato queda en el historial y en la versión del documento (1.0.0 → 1.4.0 hasta hoy).

**Empeora / deuda y riesgos aceptados**
- La comparación vive en una prueba de **integración**: según los workflows (`docs/24` §1, sin ejecutar en GitHub), un push a una rama de trabajo que solo corre unitarios no la ve y el pull request sí.
- Cada cambio de API exige regenerar el YAML a mano (copiar `target/generated-openapi.yaml`) y subir la versión.
- Una cabecera nueva no aparece en el contrato hasta que alguien la anota: `docs/16` §11 dejó `Retry-After` y `X-Degraded` como pendientes y hoy figuran en la versión 1.4.0 (5 apariciones en `docs/api/openapi.yaml`).
- Los identificadores, importes y la revisión viajan como cadenas; los IDs deben ser enteros positivos canónicos representables en `Long` (`README.md`).

> **Corrección (etapa 27, 2026-11-09):** decía que el contrato no documentaba `Retry-After` ni `X-Degraded`; ya los documenta (H3). Se matizó además lo que se afirmaba del CI (H9).
