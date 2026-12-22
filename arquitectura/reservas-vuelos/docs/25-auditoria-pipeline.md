# 25 — Auditoría del pipeline: tests que no corren, gates que no frenan y métricas que mienten

Etapa: revisión. Fecha: 2026-11-09. Entrada: [`ci.yml`](../.github/workflows/ci.yml), [`scheduled-scans.yml`](../.github/workflows/scheduled-scans.yml), `scripts/ci/*`, los cambios del [`pom.xml`](../pom.xml), el [`Dockerfile`](../Dockerfile) y la imagen que produce.
Este paso **identifica y ordena**: no corrige nada. **Remediación aplicada el 2026-11-09: ver §10** (los 13 hallazgos se atendieron; lo que sólo puede comprobarse en GitHub queda marcado).

> **Límite de esta auditoría, dicho primero.** Los workflows **nunca se ejecutaron en GitHub** (este directorio no es un repositorio git). No existe una corrida real, ninguna imagen publicada, ninguna entrada de caché ni ningún issue que inspeccionar. Cada hallazgo apunta a una línea del workflow o del `pom.xml` y está marcado con cómo se obtuvo: **[ejecutado]** = lo reproduje aquí con el mismo comando que usa el CI; **[leído + doc de GitHub]** = deducido del YAML y del comportamiento documentado de GitHub Actions, **no reproducido**. Las pruebas de detección que sólo pueden hacerse en GitHub se listan en §2 como pendientes, con su resultado esperado.

## 0. Diferencias entre el requerimiento y el repositorio real

| El requerimiento dice | Repositorio real | Efecto en la auditoría |
| --- | --- | --- |
| 650 unitarios y 148 `*IT` (`ReservationApiIT`, `MessagingFlowIT`…) | **375 unitarios y 67 `*IT`** (`PostgresPersistenceIT`, `ObservabilityIT`, `RabbitMessagingIT`, `RedisAirportCacheIT`, `AlertRulesPromtoolIT`…) | Se contrasta contra 375/67 |
| `scripts/pii-log-gate.sh` en `verify` | No existe: `NoSecretsInTestOutputListener` corre dentro de la suite y rompe la **sesión** de JUnit, no un test | Es relevante para H11 (observabilidad) |
| `OpenApiContractTest` no compara contra `docs/api/openapi.yaml`; la deriva la debe cubrir el pipeline | **No existe esa clase ni esa brecha**: `PostgresPersistenceIT.runtimeOpenApiMatchesVersionedContractAndSwaggerIsAvailable` compara el documento generado con `docs/api/openapi.yaml` con igualdad exacta | No es hallazgo; sólo corre en el nivel de integración (limitación declarada en docs/24) |
| Repositorio `repositorio de referencia` | Sin git ni remoto | Nada se pudo ejecutar sobre GitHub |
| «Plataforma de calidad externa» | SonarCloud, ejecutado sólo en `main`, **informe** | Se audita como informe |

## 1. Tabla de hallazgos

No hay hallazgos de severidad máxima: **no se encontró ningún secreto expuesto ni forma de publicar una imagen sin que pasen los tests del mismo commit** (§6). Ordenados por severidad; «método» indica cómo se obtuvo la evidencia.

| # | Hallazgo | Categoría | Evidencia | Impacto | Sev. |
| --- | --- | --- | --- | --- | --- |
| **H1** | **Un tag `vX.Y.Z` en cualquier commit publica la imagen `X.Y.Z`**, aunque ese commit nunca haya pasado por `main` ni por una revisión | versionado / gates | `ci.yml:281` — `startsWith(github.ref, 'refs/tags/v')` sin comprobar que el commit esté en `main`. Los tests **sí** corren para ese commit (`needs`, líneas 282), pero la imagen de «release» sale de una rama no revisada. **[leído]** | Un push de tag desde una rama de trabajo produce una versión semántica publicada; consumidores que fijan `X.Y.Z` reciben código no integrado | Media |
| **H2** | **`concurrency` no garantiza que cada commit de `main` se pruebe y publique**: con `cancel-in-progress: false` GitHub conserva **una** corrida pendiente por grupo y una pendiente más nueva **cancela** a la anterior pendiente | tests / versionado | `ci.yml:36-38` (grupo `ci-<ref>`, sin cancelar en `main`). El comentario de `ci.yml:34-35` afirma que en `main` y en los tags «cada commit debe quedar probado y publicado». **[leído + doc de GitHub]** | Con tres pushes seguidos a `main` mientras corre el primero, el del medio puede no tener corrida, ni imagen `sha-<commit>`: de ese commit no se puede afirmar «sus tests pasaron» | Media |
| **H3** | **Los tests de integración omitidos cuentan como ejecutados**: el piso de 60 `*IT` se cumple aunque todos se omitan | tests / métricas | `scripts/ci/test-summary.py:88` (`total += 1` cuenta cada `testcase`, también los omitidos; `:98` los cuenta aparte pero `:134` compara `total`). `AlertRulesPromtoolIT.java:22` usa `assumeTrue(Docker disponible)`. **[ejecutado]** con un informe de 2 `testcase` ambos `<skipped>`, piso 2: `exit=0` | Si Docker desaparece del runner (o cambia la imagen base), el IT que valida las 23 alertas se omite en silencio y el resumen sigue en verde | Media |
| **H4** | **El gate de dependencias no exige un mínimo de componentes**: un SBOM truncado pasa en verde | dependencias / métricas | `scripts/ci/dependency-scan.sh:29` sólo comprueba `test -s`; `evaluate-osv.py:63` imprime «Sin vulnerabilidades». **[ejecutado]** con un `bom.json` de **1** componente (el real tiene **132**): `evaluate exit=0`. Un SBOM de **0** componentes **sí** falla (OSV-Scanner sale con 128 y no escribe informe), pero el mensaje que da el script es «¿Docker o la red no disponibles?», que despista | Una configuración rota del plugin CycloneDX (scope, nombre de archivo, módulo) escanearía un subconjunto y daría un verde con la apariencia de un informe completo. Además OSV sólo reconoce el archivo si se llama `bom.json` (con `one.json`: «could not determine extractor», 127) | Media |
| **H5** | **La etiqueta OCI `version` de la imagen publicada de `main` dice `main`**, no la versión identificable que lleva `SERVICE_VERSION` | versionado | `ci.yml:328` (`labels: steps.meta.outputs.labels`) pisa el `LABEL` del Dockerfile. **[ejecutado]** `docker build --build-arg VERSION=main-abc123456789 --label org.opencontainers.image.version=main`: `label version = main` y `SERVICE_VERSION=main-abc123456789` | Dos «versiones» distintas para la misma imagen; la etiqueta `version` de las imágenes de `main` no identifica nada. (La etiqueta `revision` sí es el SHA: ver §4) | Media |
| **H6** | **La caché de la base de Trivy nunca acierta**: clave semanal y un trabajo que corre una vez por semana | métricas / tiempo | `scheduled-scans.yml:24` (`47 6 * * 1`) + `:131` (`key: trivy-db-<semana ISO>`). Cada ejecución estrena una clave nueva; sólo acertaría un segundo disparo manual de la misma semana. docs/24 §2 afirma que «acierta toda la semana». Tamaño medido de la base: **≈ 3,1 GB** en disco (≈ 951 MiB la base principal). **[leído]** + medición de tamaño | Cada lunes se baja la base entera (≈ 9 min medidos) **y** se escribe una entrada nueva que, junto a las de Maven y buildx, presiona el cupo de caché del repositorio (límite de GitHub de 10 GB por repositorio, **de memoria, no verificado**) y desaloja las demás. Es el caso «una clave que nunca acierta» del requerimiento | Media |
| **H7** | **Cinco trabajos comparten la misma caché de Maven con huellas distintas**: gana el primero que la guarda | tiempo / métricas | `cache: maven` en `ci.yml:69, 107, 185, 222, 389`; misma clave (hash de los `pom.xml`) en todos. `setup-java` guarda sólo si no hubo acierto exacto. **[ejecutado]** huella medida con repositorios vacíos: `dependencies` **132 MiB** (84 s), `static-analysis` **178 MiB** (179 s), compilar con tests **137 MiB** (90 s); el trabajo `test` necesita además surefire, failsafe y los proveedores (≈ 318 MiB en total, medido en la etapa 22). **[leído + doc de GitHub]** el reparto de quién guarda | El trabajo más rápido (`dependencies`, ≈ 1 min) probablemente fija una caché de **132 MiB**; el trabajo más largo (`test`) la restaura incompleta y **vuelve a descargar lo que falta en cada corrida sin guardarlo**: «con caché» se parece a «en frío» sin que nada falle | Media |
| **H8** | **Si falla SpotBugs, el panel de la corrida no dice por qué** | observabilidad del pipeline | `ci.yml:191-199`: el trabajo sólo ejecuta Maven y, si falla, sube un XML; no hay anotación ni resumen (a diferencia de `test` y `dependencies`). **[leído]**; en local el motivo sólo aparece en el log de Maven (55 hallazgos sin exclusiones) | Un fallo de análisis estático obliga a abrir el log: la forma en que un gate se responde con «rerun» | Media |
| **H9** | **Un re-run de una corrida vieja de `main` mueve la etiqueta móvil `main` hacia atrás** | versionado | `ci.yml:309` (`type=ref,event=branch`) sin comprobar que el commit sea la punta de `main`; el escaneo semanal baja `ghcr.io/<repo>:main` (`scheduled-scans.yml`, paso «Bajar la última imagen de main»). **[leído + doc de GitHub]** (GitHub permite re-ejecutar corridas anteriores) | `main` apunta a una imagen vieja y Trivy escanea lo que no es lo último | Baja |
| **H10** | **El trabajo `sonar` termina en verde cuando no analizó nada** | gates / métricas | `ci.yml:374-376`: sin `SONAR_TOKEN` sólo emite un `::notice` y el trabajo concluye `success`. **[leído]** | Una corrida de `main` en verde parece incluir un análisis de calidad que no existió. Es un informe, no un gate (declarado), pero el verde confunde | Baja |
| **H11** | **`ignoreUntil` está deprecado en OSV-Scanner v2.7.1** | gates / dependencias | `osv-scanner.toml:10,15`. **[ejecutado]** el escáner imprime: «`ignoreUntil` which has been deprecated in favor of `effectiveUntil`» | Si una versión futura deja de leerlo, la excepción pasa a ser permanente (sin caducidad) o deja de aplicarse. La imagen está fijada por digest, así que no cambia sola | Baja |
| **H12** | **Dos fuentes de verdad para pisos y excepciones** | gates (reproducibilidad) | Los pisos `MIN_UNIT_TESTS=360` / `MIN_IT_TESTS=60` viven en el YAML (`ci.yml:45-46`) y se vuelven a escribir a mano en docs/24 §9; las mismas dos CVE están en `.trivyignore` **y** en `osv-scanner.toml` con fechas escritas dos veces. **[leído]** | El diseño dice que los umbrales viven en archivos del repositorio y no en el YAML; estos dos números sí. Una excepción renovada en un archivo y no en el otro da veredictos distintos | Baja |
| **H13** | **El SBOM no coincide exactamente con lo que contiene la imagen** | dependencias | **[ejecutado]** SBOM = **132** componentes = `dependency:list -DincludeScope=runtime` (**132**, diferencia 0: el *scope* es correcto y no entra ninguna dependencia de test). Contra los **121** jars de `/app/lib`: **12** `spring-boot-starter-*` en el SBOM que no son jars en la imagen y **1** jar en la imagen (`spring-boot-jarmode-tools-3.5.16`) que no está en el SBOM | Diferencia mínima y sin riesgo hoy (el jar que falta es de Spring Boot y de la misma versión que el resto), pero es la prueba de que SBOM e imagen no son idénticos | Baja |

## 2. Tabla de detección

**[E]** = ejecutado aquí. **[GH]** = sólo se puede hacer sobre un repositorio en GitHub (pendiente).

| # | Prueba concreta | Si está bien | Si está mal |
| --- | --- | --- | --- |
| H1 | **[GH]** Crear una rama `prueba/x`, empujar un tag `v9.9.9` sobre su commit | El trabajo `publish` no corre (o falla) porque el commit no está en `main` | `publish` corre y aparece `ghcr.io/<repo>:9.9.9` |
| H2 | **[GH]** Empujar tres commits seguidos a `main` y mirar la pestaña Actions | Tres corridas completas | Una corrida figura como «cancelada» y no existe la etiqueta `sha-` de ese commit |
| H3 | **[E]** `test-summary.py --root <informes con todo omitido> --min-it 2` | Código 1 («omitidos») | **Código 0** (medido) |
| H4 | **[E]** SBOM de 1 componente llamado `bom.json` → OSV → `evaluate-osv.py` | El gate falla por «pocos componentes» | **`evaluate exit=0`** (medido). Con 0 componentes: `osv exit=128`, sin informe, mensaje engañoso |
| H5 | **[E]** `docker build … --label org.opencontainers.image.version=main` y `docker image inspect` | `version` = la versión del build | `label version = main` (medido) |
| H6 | **[GH]** Listar las cachés tras dos lunes (`gh cache list`) | Una entrada `trivy-db-…` reutilizada | Una entrada **nueva cada semana**, cada una de cientos de MB, y el paso «Bajar base» tarda lo mismo |
| H7 | **[GH]** `gh cache list` tras tres corridas: tamaño de la entrada de Maven; y la duración de la descarga en el trabajo `test` con y sin acierto | Una entrada de ≈ 300 MiB y `test` sin descargas | Entrada de ≈ 130 MiB, y `test` baja dependencias en cada corrida |
| H8 | **[E]** Quitar `config/spotbugs-exclude.xml` y correr `./mvnw compile spotbugs:check` mirando sólo lo que mostraría el panel | Una anotación con el hallazgo | 55 hallazgos únicamente en el log de Maven (medido); el trabajo no tiene ningún paso de resumen |
| H9 | **[GH]** Re-ejecutar la corrida de un commit anterior de `main` y mirar `docker buildx imagetools inspect ghcr.io/<repo>:main` | `main` sigue en la punta | `main` apunta al digest del commit viejo |
| H10 | **[GH]** Ejecutar `main` sin `SONAR_TOKEN` | El trabajo figura como «omitido» | Figura en verde |
| H11 | **[E]** `docker run … osv-scanner scan source -L target/bom.json --config osv-scanner.toml` | Sin avisos de deprecación | «`ignoreUntil` … deprecated» (medido) |
| H12 | **[E]** `grep -n "MIN_UNIT_TESTS" .github/workflows/ci.yml docs/24-pipeline-ci.md` y `grep exp: .trivyignore; grep ignoreUntil osv-scanner.toml` | Un solo origen | Dos orígenes (medido) |
| H13 | **[E]** `./mvnw dependency:list -DincludeScope=runtime` frente a `cyclonedx:makeAggregateBom` y frente a `ls /app/lib` de la imagen | Tres listas iguales | SBOM = lista = 132; imagen: +1 jar / −12 starters (medido) |

**Pruebas de la lista del requerimiento que no se pudieron hacer, y por qué:** romper un test y empujar (no hay remoto), PR desde un fork (idem), `workflow_dispatch` con una dependencia vulnerable y verificar el issue y su comentario en la segunda noche (idem), cobertura de la plataforma frente a la de sólo unitarios (SonarCloud no se ejecutó; la comparación se hizo con **JaCoCo**, §5).

## 3. Medición de tiempos

**No existe una corrida real**: todos los tiempos son de **este equipo (cargado)** y no sustituyen la medición en un runner. «En frío» = repositorio Maven o caché de capas vacíos.

| Etapa | En frío | Con caché | Presupuesto declarado (docs/24, **estimado**) |
| --- | --- | --- | --- |
| `dependencies` (SBOM + OSV) | **84 s** sólo el SBOM con repositorio vacío (+ bajar la imagen de OSV: **no medido**) | **30 s** (SBOM ≈ 25 s + OSV 4 s) | 1-1,5 min |
| `static-analysis` | **179 s** (compilar + plugin SpotBugs, repositorio vacío) | **48 s** | 1,5-2,5 min → **la medición en frío lo supera** |
| `test` (unitarios + integración + cobertura) | Resolución de dependencias de test **90 s** + el resto | **3 min 58 s** (con los servicios de compose ya levantados) | 6-8 min |
| Imágenes de los `*IT` | ≈ **1,3 GB** a bajar en cada corrida (postgres 433 MB, rabbitmq 391 MB, prometheus 410 MB, redis 58 MB, tamaños de `docker images`) | — | Incluido en el anterior; **sin medir** |
| `image-build` / `publish` | **5 min 12 s** | **14-34 s** | 2-4 min |
| Trivy (programado) | **≈ 9 min** (la base) | **24 s** | — |

Camino de `push` a `main` declarado: ≈ 12 min (objetivo ≤ 15). **Con lo medido, el único término que la medición pone en duda es el análisis estático en frío (179 s frente a 1,5-2,5 min); el resto no se puede confirmar ni refutar sin un runner.** Tiempo que el diseño no cuenta: bajar las imágenes de los `*IT` y la imagen del escáner de dependencias (**481 MB** según `docker images`) en cada corrida (ninguna se cachea).

## 4. Verificación de la trazabilidad del artefacto

**No hay imagen publicada**: no existe digest, ni registro, ni corrida que citar. Lo que se puede afirmar hoy es cada eslabón **por separado**, con lo que sí se midió:

| Eslabón | Comprobación | Resultado |
| --- | --- | --- |
| Los tests del commit gobiernan la publicación | `ci.yml:282` `needs: [test, static-analysis, dependencies]`; sin `continue-on-error` en ningún trabajo (`grep`) | ✓ **[leído]**; `if: always()` sólo en pasos de informe (`ci.yml:81, 128, 146, 232`) |
| El build falla sin versión ni commit | `docker build -t x .` sin argumentos | ✓ **[ejecutado]** (docs/23, 2,2 s) |
| La imagen lleva el commit | `docker image inspect --format '{{ index .Config.Labels "org.opencontainers.image.revision" }}'` | ✓ **[ejecutado]**: `revision` = el SHA pasado; el trabajo `publish` lo compara con `github.sha` (`ci.yml`, paso final) |
| La imagen lleva una versión coherente | `…Labels "org.opencontainers.image.version"` frente a `SERVICE_VERSION` | ✗ **[ejecutado]**: `main` frente a `main-abc123456789` (H5) |
| De la imagen al commit y al revés | Etiqueta `sha-<40>` y digest en el resumen | **[leído]**; depende de que la corrida exista (H2) |
| Lo que se referencia es inmutable | El **digest** (`ghcr.io/<repo>@sha256:…`) lo es; `sha-<40>` y `X.Y.Z` son etiquetas reescribibles; `main` es móvil (H9) | ✓ si se consume por digest |
| Las acciones no pueden cambiar debajo | Las 9 acciones van fijadas por SHA de 40 caracteres | ✓ **[ejecutado]**: la API de GitHub devuelve **200** para los **9 SHA** (`curl api.github.com/repos/<repo>/commits/<sha>`) |

**Qué NO se puede afirmar todavía:** «la imagen publicada salió de un commit cuyos tests pasaron». Hace falta una primera publicación real y recorrer la cadena: `docker buildx imagetools inspect ghcr.io/<repo>:sha-<commit>` → digest → `docker image inspect` → etiqueta `revision` → corrida en Actions de ese commit (con H1 y H2 resueltos, el recorrido es completo).

## 5. Estado real de cada gate

| Control | ¿Puede dejar la corrida en rojo? | ¿Qué frena? | Umbral y comando a mano | Tarda | Cómo se comprobó |
| --- | --- | --- | --- | --- | --- |
| Tests unitarios + invariantes (`ArchitectureTest`, contrato OpenAPI, escáner de secretos) | **Sí** | `publish` e `image-build` (por `needs`); el merge del PR sólo si es *required check* | `src/test`; `./mvnw -Pintegration verify` | 3:58 (local) | Informes sintéticos con las 2 invariantes rotas **[E]**; log real del gate de cobertura **[E]** |
| Pisos de tests (360 / 60) | **Sí, salvo con omitidos (H3)** | Igual | **YAML** `ci.yml:45-46` (H12); `test-summary.py --min-unit 360 --min-it 60` | < 1 s | Sin informes de integración + piso 60: código 1 **[E]**. Todo omitido: código 0 **[E]** |
| Cobertura JaCoCo (≥ 92 % líneas, ≥ 78 % ramas) | **Sí** | Igual | `pom.xml:271-283`; `./mvnw -Pintegration verify` | dentro de `verify` | Falló con datos de sólo unitarios (82,1 % / 73,5 %): `Rule violated … 0.82 … 0.92` **[E]**; pasó con unitarios + integración (96,2 % / 82,4 %) **[E]** |
| SpotBugs | **Sí** | Igual | `pom.xml` + `config/spotbugs-exclude.xml`; `./mvnw compile spotbugs:check` | 48 s (179 s en frío) | 55 hallazgos sin exclusiones, 0 con ellas **[E]**. Sin motivo legible en el panel (H8) |
| Dependencias (OSV, CVSS ≥ 7,0) | **Sí, salvo SBOM truncado (H4)** | Igual | `dependency-scan.sh` (`OSV_FAIL_CVSS`) + `osv-scanner.toml`; `bash scripts/ci/dependency-scan.sh` | 30 s | Rojo con el informe sin excepciones y con umbral 6,0; verde con las excepciones **[E]** |
| `image-build` (PR) | **Sí** | El merge, si es *required check* | `Dockerfile`; `docker build … --build-arg` | 14 s-5 min | Sin `VERSION`/`REVISION`: falla en 2,2 s **[E]** |
| `publish` | **Sí** (build, push o comparación de `revision`) | La publicación | — | **sin medir** | **[leído]** |
| SonarCloud | Sí (con `qualitygate.wait`), pero **verde si no hay token (H10)** | **Nada**: informe, no está en `needs` de `publish` | Quality Gate **en el servidor**: **no se reproduce con un comando local** | — | **No ejecutado** |
| Trivy semanal | Sí | **Nada**: abre un issue | `.trivyignore`; comandos de docs/23 §2 | 24 s con base / 9 min sin ella | Local sobre la imagen **[E]**; la caché nunca acierta (H6) |
| Dependencias diario (OSV) | Sí | **Nada**: abre un issue | Igual que arriba | 30 s | **[E]** el comando; el issue **no se probó** |

**Cobertura de «lo que declara cubrir el conjunto»:** el punto ciego de OSV (jars embebidos y paquetes del SO) lo cubre Trivy semanal. Existe, corre (en cuanto haya imagen) y avisa por issue; **pero** hoy su caché nunca acierta (H6), escanea la etiqueta móvil `main` (H9) y, comprobado, **no hay jars embebidos** en la imagen actual (`unzip -l /app/app.jar` sin entradas `.jar`).

## 6. Lo que se comprobó y está bien (sin hallazgo)

| Punto | Evidencia |
| --- | --- |
| Los tests corren **antes** de construir y publicar | `ci.yml:249, 282` `needs` |
| Corre `verify`, no sólo `test` | `ci.yml` paso «Unitarios + integración»: `./mvnw -Pintegration verify` → 67 `*IT` ejecutados y contados **[E]**: el piso de 60 vive en `ci.yml:46` y la salida de Maven dice `Tests run: 67` |
| Ningún `continue-on-error`; `if: always()` sólo en pasos de informe | `grep` sobre los dos workflows **[E]** |
| Cuenta de tests = la de la suite | El resumen reportó **375 y 67**, iguales a `Tests run:` de Maven (surefire y failsafe) **[E]** |
| SBOM en el *scope* correcto | 132 = 132 con `dependency:list -DincludeScope=runtime`; sin dependencias de test **[E]** |
| Gate de dependencias no mira un directorio vacío | Escanea el SBOM del árbol resuelto, no el árbol de trabajo (un checkout limpio no tiene `.jar`) |
| Secretos | Ningún secreto en texto plano; sólo `secrets.GITHUB_TOKEN` (`ci.yml:299`, `scheduled-scans.yml:137`) y `secrets.SONAR_TOKEN` (por entorno, `ci.yml:372`); sin `set -x`, sin `echo` de variables, sin pasar credenciales por la línea de comandos **[E]** (`grep`) |
| Informes de tests no filtran la configuración | `TEST-*.xml` de surefire: **0** coincidencias de `env.` o `PASSWORD`; llevan propiedades del sistema (`user.home`, `sun.java.command`, es decir, los `-D` de la línea de comandos): un secreto pasado con `-D` acabaría en el artefacto, hoy ninguno se pasa **[E]** |
| Fork | Dispara `pull_request` (no `pull_request_target`); ningún trabajo de PR usa secretos; `publish` sólo en `push` **[leído]** |
| Permisos | `permissions: {}` global y bloque por trabajo; `packages: write` sólo en `publish` (`ci.yml:287`); `issues: write` sólo en los trabajos programados **[leído]** |
| Acciones fijadas | 9/9 SHA, todos existen en GitHub **[E]**; escáneres fijados por digest |
| Cachés sin solapamiento de rutas | `~/.m2/repository` (setup-java), `~/.m2/wrapper`, `~/.cache/trivy`, `type=gha`: rutas distintas **[leído]** |
| Programados: segunda noche | Buscan un issue abierto con el mismo título y **comentan** en lugar de abrir otro; lo cierran solos al volver a pasar (`scheduled-scans.yml:88-92, 102-104`). La **búsqueda** por título con símbolos (`:`, `(`) **no se pudo probar** sin GitHub |
| Programados: fork | Los programados sólo corren en el repositorio original; `workflow_dispatch` exige permiso de escritura **[leído]** |

## 7. Mitigación propuesta por hallazgo (sin código)

| # | Mitigación |
| --- | --- |
| H1 | Antes de publicar un tag, comprobar que su commit es ancestro de `main` (o publicar tags sólo desde un workflow que parta de `main`); proteger los tags `v*` en la configuración del repositorio |
| H2 | Un grupo de concurrencia por commit en `main` y tags (por ejemplo, incluir `github.sha`), de modo que nunca se cancele una pendiente |
| H3 | Que el resumen reste los omitidos del conteo de ejecutados y falle si hay omitidos en el nivel de integración (o lista blanca explícita) |
| H4 | Piso de componentes en el SBOM (por ejemplo, el recuento de `dependency:list` o un mínimo) y un mensaje distinto para «OSV no encontró paquetes» frente a «Docker o la red fallaron» |
| H5 | Hacer que una sola fuente fije `version`: quitar el `LABEL version` del Dockerfile o pasar el mismo valor a `metadata-action` |
| H6 | Fijar una clave que sí pueda acertar entre corridas (por ejemplo, por día) con renovación diaria o no cachear una base que se usa una vez por semana; medir el tamaño real comprimido |
| H7 | Separar las cachés por trabajo (`cache-dependency-path` distinto o prefijos de clave) o guardar la caché sólo desde el trabajo que cubre toda la huella |
| H8 | Añadir un paso de resumen en `static-analysis` que lea `target/spotbugsXml.xml` y publique el hallazgo con anotación |
| H9 | Publicar la etiqueta móvil `main` sólo si el commit es la punta de `main`; que el escaneo semanal baje por digest o `sha-` y no por `main` |
| H10 | Mover la decisión «hay token» fuera del trabajo (variable de repositorio) para que el trabajo figure omitido, no verde |
| H11 | Cambiar `ignoreUntil` por `effectiveUntil` y volver a comprobar que la excepción caduca |
| H12 | Mover los pisos a un archivo del repositorio que lean el script y el workflow; generar una excepción de la otra o validar que coinciden |
| H13 | Documentar la diferencia o igualar SBOM e imagen (incluir `spring-boot-jarmode-tools`) |

## 8. Limitaciones asumidas (no son hallazgos)

| Limitación | Por qué no es un hallazgo |
| --- | --- |
| Los `*IT` no corren en el build de la imagen | Decisión documentada: corren en `test`, antes de construir |
| Los gates sólo frenan el **merge** si se marcan como *required status checks* | Declarado en docs/24 §8 y §10; no se puede hacer desde un archivo. **Residual:** hasta entonces un PR con tests en rojo se puede mergear; el CI de `main` lo detecta y **no publica** (los gates sí frenan la publicación) |
| SonarCloud y Trivy semanal no frenan nada | Declarados informes; cada uno está nombrado como tal en docs/24 §8 |
| Un push a una rama de trabajo sólo corre los unitarios | Retroalimentación rápida declarada; el PR corre todo |
| Dos CVE críticas de `spring-webmvc` en las listas de excepciones | Sin versión corregida en la rama; caducan el 2026-12-31; no se evaluó su alcance |
| El contrato OpenAPI sólo se compara en el nivel de integración | Declarado; en el PR sí se ve |
| Sin firma de imagen ni atestación de procedencia (`provenance: false`) | Fuera de alcance; la trazabilidad se apoya en el digest y la etiqueta `revision` |
| Workflows nunca ejecutados en GitHub | Límite de esta auditoría (cabecera); sus pruebas están en la columna **[GH]** de §2 |

## 9. Orden sugerido de remediación

Criterio: **primero lo que permite publicar algo sin que se pueda demostrar de qué commit salió o sin tests de ese commit; después los números que parecen información y no lo son; después lo que hace que el equipo esquive el pipeline (tiempo, motivos ilegibles); al final lo cosmético.**

1. **H1** y **H2** — tocan la afirmación central («la imagen publicada salió de un commit cuyos tests pasaron»): un tag sin revisión publica una versión, y un commit de `main` puede quedarse sin corrida.
2. **H3** y **H4** — números que dan verde sin medir: IT omitidos que cuentan como ejecutados y SBOM truncado.
3. **H5** y **H9** — trazabilidad: versión incoherente en la imagen y etiqueta `main` que puede retroceder.
4. **H7** y **H6** — tiempo y cupo de caché: la caché de Maven incompleta ralentiza el trabajo más largo y la de Trivy nunca acierta; son los que más empujan al equipo a esquivar el pipeline.
5. **H8** — el único gate con un fallo ilegible sin abrir el log.
6. **H10, H11, H12, H13** — informes engañosos, deuda de herramienta y duplicados.

## 10. Remediación (2026-11-09)

Los 13 hallazgos se atendieron en el orden de §9. **Verificado aquí** = ejecutado con el mismo comando que usa el CI; **sin ejecutar en GitHub** = escrito y validado con `actionlint`, pero su efecto depende de GitHub y sigue en la columna **[GH]** de §2.

| # | Cambio | Verificado aquí | Pendiente en GitHub |
| --- | --- | --- | --- |
| H1 | `scripts/ci/main-position.sh` + el trabajo `publish` hace `fetch-depth: 0` y **falla** si un tag apunta a un commit que no está en `main` | En un repositorio git temporal con remoto: punta de `main` → `is_ancestor=true is_tip=true`; commit antiguo integrado → `true/false`; rama **sin integrar** → `false/false`; sin `origin/main` → **falla (código 2)**, nunca supone «sí» | Empujar un tag sobre `prueba/x` y comprobar que `publish` falla con «Tag fuera de main» |
| H2 | En `main` el grupo de concurrencia es el **SHA del commit** (en ramas y PR sigue siendo la rama o el PR) | Expresión validada con `actionlint` | Tres pushes seguidos a `main`: tres corridas completas |
| H3 | `test-summary.py` cuenta **ejecutados = total − omitidos**, falla si hay omitidos (`max.skipped=0`) | Informe con todo omitido: antes `exit 0`, ahora **`exit 1`** con dos anotaciones («La suite se encogió», «Tests omitidos»); informes reales: 378 ejecutados / 0 omitidos, 67 / 0 | — |
| H4 | `check-sbom.py` exige que el SBOM sea **exactamente** `dependency:list -DincludeScope=runtime`; OSV debe declarar haber escaneado tantos paquetes como componentes tiene el SBOM; mensajes distintos para 128 (sin paquetes), 127 (archivo no reconocido) y red/Docker | SBOM de 1 componente: **código 1** («faltan 131 dependencias», «menos de 20 componentes»); SBOM con una dependencia de test de más: **código 1**; gate completo con el SBOM real: **código 0** (132 = 132) | — |
| H5 | Las etiquetas OCI `version`/`revision`/`source` se fijan **desde los mismos valores** que `SERVICE_VERSION`; tras publicar, el trabajo comprueba `revision`, etiqueta `version` y `SERVICE_VERSION` | `docker build` con esas etiquetas: `version = main-abc123456789`, `SERVICE_VERSION = main-abc123456789`, `revision = <SHA>` (antes: `main` frente a `main-abc…`) | La comprobación posterior a la publicación |
| H6 | **Se quita** la caché de la base de Trivy: el trabajo corre una vez por semana y una clave semanal no puede acertar | Lectura del cron y de la clave; la afirmación «acierta toda la semana» de docs/24 se corrigió | `gh cache list` tras dos lunes: ninguna entrada `trivy-db-*` |
| H7 | `cache: maven` sale de `setup-java`; cada trabajo guarda su propia entrada `maven-<trabajo>-<hash pom>` con `restore-keys` del mismo trabajo (los 5 trabajos de `ci.yml` y el de `scheduled-scans.yml`) | `actionlint` 0 errores; huellas medidas: `dependencies` 132 MiB, `static-analysis` 178 MiB, compilar con tests 137 MiB | Tamaño de cada entrada y que `test` ya no descargue en cada corrida. **Costo conocido:** más entradas (una por trabajo y por `pom.xml`), por debajo del cupo salvo muchas ramas |
| H8 | `spotbugs-summary.py` + paso `if: failure()` en `static-analysis`: tabla y anotaciones con **archivo y línea** | Con un informe **real** de 55 hallazgos (sin exclusiones): 55 filas y 10 anotaciones `::error file=…,line=…`; informe ausente → código 2; con exclusiones: «Sin hallazgos», código 0 | Ver las anotaciones en la pestaña de la corrida |
| H9 | La etiqueta `main` se aplica con `type=raw,value=main,enable=…` **sólo si** `is_tip=true` en un push a `main` | La lógica de `is_tip` está en la prueba de H1 | Re-ejecutar la corrida de un commit viejo: `main` no se mueve |
| H10 | `sonar` se activa con la **variable** `SONAR_ENABLED=true`: sin ella figura **omitido**; con ella y sin `SONAR_TOKEN`, **falla** con un mensaje claro | Sintaxis validada con `actionlint` | Ejecutar `main` sin la variable (gris) y con ella sin el secreto (rojo) |
| H11 | `ignoreUntil` → **`effectiveUntil`** en `osv-scanner.toml` | El escáner ya no avisa de deprecación; con `effectiveUntil` en el pasado las dos críticas **vuelven a romper** el gate (código 1) | — |
| H12 | Los pisos viven en `config/test-floors.properties` (los lee el script en el CI y en local). `ExceptionsInSyncTest` (3 tests) comprueba que `.trivyignore` y `osv-scanner.toml` registran lo mismo con las mismas fechas | Divergencia a propósito (una fecha distinta): el test **falla**; restaurado: pasa | — |
| H13 | Documentado: el SBOM = las dependencias de ejecución de Maven (ahora comprobado a diario en cada ejecución); la imagen añade `spring-boot-jarmode-tools` (jar de Spring Boot, misma versión) que el escaneo semanal de la **imagen** con Trivy sí ve | SBOM = `dependency:list` = 132 | — |

**Resultado de la suite completa tras los cambios:** 378 unitarios (+3 de `ExceptionsInSyncTest`) y 67 de integración, 0 fallos, 0 omitidos, `All coverage checks have been met`, 3 min 19 s en este equipo.

### Qué queda abierto

| Residuo | Por qué |
| --- | --- |
| Efecto en GitHub de H1, H2, H6, H7, H9 y H10 | Dependen de la plataforma; están escritos y validados con `actionlint`, y su prueba es la columna «Pendiente en GitHub». **No se verificó ninguna sobre una corrida real** |
| *Required status checks* | Siguen sin configurarse (no se puede desde un archivo): hasta entonces un PR con tests en rojo puede mergearse; `main` no publicará |
| Protección de tags `v*` | H1 impide publicar un tag fuera de `main`, pero **crear** el tag sigue siendo posible; la regla de protección de tags se configura en el repositorio |
| Búsqueda del issue por título en los programados | Sigue sin poder probarse sin GitHub (la segunda noche podría abrir un issue duplicado si la búsqueda con símbolos no coincide) |
| Bit de ejecución de `mvnw` | `git ls-files -s mvnw` debe empezar por `100755` antes del primer push |
| Cupo de caché (10 GB por repositorio, **de memoria, no verificado**) | H7 aumenta el número de entradas; vigilar con `gh cache list` |
| Imágenes de los `*IT` y del escáner sin caché | ≈ 1,3 GB y 481 MB a bajar en cada corrida: declarado en §3, no resuelto |
| Dos CVE críticas de `spring-webmvc` | En `osv-scanner.toml` y `.trivyignore` hasta 2026-12-31 |
