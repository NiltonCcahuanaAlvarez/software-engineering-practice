# ADR 0024 — Pipeline de CI: gates cuyo umbral vive en el repositorio y publicación solo tras probar el mismo commit

- **Estado:** Aceptada. **Los workflows nunca se ejecutaron en GitHub**; lo escrito se validó con `actionlint` y cada gate se probó en local
- **Fecha de la decisión:** 2026-11-09
- **Redactado:** 2026-11-09
- **Etapa de origen:** 24 (implementación) y 25 (auditoría y remediación)
- **Documentos:** `docs/24-pipeline-ci.md`, `docs/25-auditoria-pipeline.md` (§10), `.github/workflows/ci.yml`, `.github/workflows/scheduled-scans.yml`
- **Relacionados:** 0005 (los `*IT` corren en el trabajo `test`), 0022 (la imagen que se construye), 0023 (la imagen nace como `prod`), 0025 (el escáner de dependencias)
- **Custodia:** `pom.xml` (gate de cobertura), `config/spotbugs-exclude.xml`, `config/test-floors.properties`, `osv-scanner.toml`, `ExceptionsInSyncTest`, `DockerignoreTest`, `scripts/ci/*` (probados con informes reales y sintéticos), `actionlint`

## Contexto

No existía ningún workflow: nadie corría los tests salvo a mano, y no había cobertura, análisis estático ni escaneo de dependencias. Los controles que viven solo en el YAML se «responden con *rerun*»: la única forma de reproducir un fallo es empujar un commit, y la salida barata es bajar el umbral. Los pull requests desde un fork no reciben secretos. El pipeline **no despliega**: termina en la imagen publicada.

## Decisión

Tres controles bloqueantes, cada uno con su **umbral y sus excepciones en un archivo del repositorio** y con el **mismo comando en el CI y en local**: tests con cobertura (`./mvnw -Pintegration verify`; umbrales de 92 % de líneas y 78 % de ramas en el `pom.xml`, y `config/test-floors.properties` con pisos de ejecutados y cero omitidos), SpotBugs (`./mvnw -Djacoco.skip=true compile spotbugs:check`, exclusiones en `config/spotbugs-exclude.xml`) y vulnerabilidades en dependencias (`bash scripts/ci/dependency-scan.sh`, 0025). Los tests corren **antes** de construir y la imagen se publica **solo desde `main` o desde un tag cuyo commit ya está en `main`** (`scripts/ci/main-position.sh`), solo si pasaron los tres controles **del mismo commit** (`needs`). Un push a una rama de trabajo corre solo los unitarios; el pull request corre todo y construye la imagen **sin publicarla**. En `main` cada commit tiene su **propio grupo de concurrencia**. Ningún gate de pull request usa un secreto; SonarCloud, que lo necesita, es un **informe** que solo corre en `main`. Las acciones van fijadas por SHA de commit y los permisos se declaran por trabajo.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Umbrales y exclusiones en el YAML del workflow | No se pueden reproducir en local; invitan a bajar el umbral | — |
| Cobertura medida solo con los unitarios | Mide 82,1 % de líneas frente a 96,1 % combinada: deja a los adaptadores como sin pruebas | — |
| SonarCloud como gate de pull request | Necesita un secreto y su Quality Gate vive en el servidor: no es reproducible ni sirve desde un fork | Que el repositorio sea de la organización y el gate se configure como código |
| Publicar desde cualquier rama o tag | Una imagen de una rama no revisada llevaría una versión | — |
| Registro con credencial de larga duración (Docker Hub) | GHCR autentica con el token efímero de la corrida | — |
| Desplegar desde el mismo workflow | Otro ciclo de vida y otros permisos: cada cambio de la estrategia tocaría el archivo que prueba el código | Un entorno de despliegue definido |

## Consecuencias

**Mejora**
- Reproducible: cada gate falla y pasa con el mismo comando en local; se comprobó cada uno en rojo y en verde (`docs/24` §9, `docs/25` §10): cobertura con datos de solo unitarios (`Rule violated … 0.82 … 0.92`), SpotBugs sin exclusiones (55 hallazgos), SBOM truncado, excepciones caducadas.
- El resumen de la corrida nombra la causa (invariante rota, cobertura, escáner de secretos) sin abrir el log (`scripts/ci/test-summary.py`).
- Una imagen publicada tiene la etiqueta `sha-<commit>`, el commit en `org.opencontainers.image.revision` y la versión en `SERVICE_VERSION`, y el trabajo lo comprueba tras publicar.

**Empeora / deuda y riesgos aceptados**
- **Nunca se ejecutó en GitHub**: la concurrencia por commit, las cachés por trabajo, la etiqueta móvil `main`, el login en GHCR y los issues de los escaneos programados están sin probar.
- Los gates bloquean la **publicación** por construcción; bloquear el **merge** exige marcar los cuatro *checks* como obligatorios en la configuración del repositorio, que no se puede hacer desde un archivo.
- El trabajo `test` tarda ≈ 4 min en local y baja ≈ 1,3 GB de imágenes en cada corrida; las cachés son cinco entradas de Maven (una por trabajo) más la de buildx.
- El análisis estático arrancó con **55 hallazgos revisados a mano y excluidos** (la mayoría `EI_EXPOSE_REP*` por inyección de dependencias) y un olor conocido (`synchronized` sobre un `AtomicLong` en `CachingAirportCatalog`).
- `SONAR_ENABLED`, `SONAR_TOKEN` y los *required status checks* se configuran a mano en GitHub y no hay forma de probarlos desde el repositorio.
