# ADR 0025 — Escaneo de dependencias con OSV-Scanner sobre el SBOM en cada cambio y Trivy semanal sobre la imagen

- **Estado:** Aceptada
- **Fecha de la decisión:** 2026-11-09
- **Redactado:** 2026-11-09
- **Etapa de origen:** 24 (§7 de `docs/24`); remediado en 25 (H4, H11, H13)
- **Documentos:** `docs/24-pipeline-ci.md` §7, `docs/23-auditoria-imagen.md` (H2, §9), `docs/25-auditoria-pipeline.md` (H4, H6, H11)
- **Relacionados:** 0024 (dónde se ejecuta), 0022 (la imagen que Trivy escanea)
- **Custodia:** `scripts/ci/dependency-scan.sh`, `scripts/ci/check-sbom.py`, `scripts/ci/evaluate-osv.py`, `osv-scanner.toml` y `.trivyignore` (sincronizados por `ExceptionsInSyncTest`)

## Contexto

Un checkout limpio **no tiene un solo `.jar`**: un escáner de directorios no tendría nada que mirar y reportaría cero vulnerabilidades en verde. Lo que entra a la imagen son las dependencias **resueltas**, transitivas incluidas. Los escáneres por coordenadas son exactos y rápidos pero no ven un `.jar` dentro de otro ni los paquetes del sistema operativo; los de huella lo ven a cambio de una base local de cientos de megas. Un control en el pull request no puede depender de un secreto, y el repositorio no recibe commits todos los días mientras se publican CVE.

## Decisión

En cada pull request, push a `main` y tag, y **a diario por `schedule`**: `cyclonedx:makeAggregateBom` genera el SBOM de las dependencias **de ejecución resueltas**; `check-sbom.py` exige que contenga **exactamente** lo que dice `dependency:list -DincludeScope=runtime` (132 componentes hoy); **OSV-Scanner** (v2.7.1, por digest) lo consulta por coordenadas y debe declarar haber escaneado tantos paquetes como componentes tiene el SBOM; `evaluate-osv.py` aplica el umbral: **CVSS ≥ 7,0 o sin dato rompe**, las medias se informan. Las excepciones viven en `osv-scanner.toml` con motivo y **fecha de caducidad** (`effectiveUntil`). **Cada lunes**, **Trivy** (0.58.1, por digest) escanea la **imagen publicada** (`ghcr.io/<repo>:main`), cubriendo el punto ciego de OSV. El workflow programado está escrito para abrir o comentar un issue ante un fallo y cerrarlo al volver a pasar (**sin ejecutar en GitHub**).

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Escanear el directorio de trabajo | No hay `.jar` que escanear: daría cero y verde | — |
| Trivy en cada pull request | **≈ 951 MiB** de base más una base de Java, **≈ 3,1 GB** en disco y **≈ 9 min** la descarga (medidos); 24 s con la base ya descargada | Una caché de base que sí acierte entre corridas |
| OWASP Dependency-Check | Identifica por nombre de archivo y CPE y mantiene una copia local de la NVD; **no se midió aquí** | Necesitar su cobertura de jars embebidos con un presupuesto de tiempo mayor |
| Solo alertas de Dependabot | No es un gate: no deja la corrida en rojo | — |

## Consecuencias

**Mejora**
- Medido: **36 s** de punta a punta (SBOM incluido; OSV tarda **4 s**), sin base local, sin credenciales y apto para forks.
- Antes de remediar, Trivy sobre la imagen encontró **22** vulnerabilidades HIGH/CRITICAL; tras subir versiones quedan **2** (`spring-webmvc` 6.2.19, sin versión corregida en su rama, registradas hasta 2026-12-31). OSV coincide en esas dos y añade dos de severidad media (`commons-lang3`, `log4j-api`) que informa sin romper.
- Un SBOM truncado, uno con dependencias de test o una excepción vencida **fallan** (comprobado: 1 de 131 componentes, `junit-jupiter` de más, `effectiveUntil` en el pasado).

**Empeora / deuda y riesgos aceptados**
- **Punto ciego del escáner rápido**: `.jar` embebidos y paquetes del sistema operativo solo se revisan **una vez por semana**. Hoy no hay `.jar` anidados en la imagen (`unzip -l /app/app.jar` sin entradas `.jar`) y 0 vulnerabilidades en Alpine.
- Depende de la API pública de OSV: si no responde, el gate **falla cerrado** con código 2 (no pasa en verde).
- OSV solo reconoce el SBOM si se llama `bom.json` o `*.cdx.json`.
- Las excepciones están duplicadas en dos formatos (`osv-scanner.toml` y `.trivyignore`); `ExceptionsInSyncTest` evita que diverjan.
- El SBOM y la imagen no son idénticos: 12 *starters* sin `.jar` en el SBOM y `spring-boot-jarmode-tools` en la imagen y no en el SBOM (el escaneo semanal de la imagen sí lo ve).
- Dependabot (docker, maven y acciones), los escaneos programados, la creación de issues y las cachés **nunca se ejecutaron**: solo los comandos locales se probaron (0024).

> **Corrección (etapa 27, 2026-11-09):** describía como hecho un comportamiento del workflow programado que nunca se ejecutó (H9).
