# 24 — Pipeline de CI: prueba, calidad, seguridad y publicación de la imagen

Etapa: implementación. Fecha: 2026-11-09. Archivos: [`ci.yml`](../.github/workflows/ci.yml), [`scheduled-scans.yml`](../.github/workflows/scheduled-scans.yml), [`dependabot.yml`](../.github/dependabot.yml), `scripts/ci/*`, `osv-scanner.toml`, `config/spotbugs-exclude.xml` y los gates del [`pom.xml`](../pom.xml).

> **Actualizado tras la auditoría ([docs/25](25-auditoria-pipeline.md) §10, 2026-11-09):** los tags sólo publican commits de `main`; en `main` cada commit tiene su propio grupo de concurrencia; los tests omitidos ya no cuentan como ejecutados y los pisos viven en `config/test-floors.properties`; el SBOM se contrasta con `dependency:list`; las cachés de Maven son una por trabajo y la base de Trivy no se cachea; la etiqueta móvil `main` sólo avanza; `sonar` se activa con la variable `SONAR_ENABLED`. Donde una frase de abajo siga el diseño anterior, manda esta nota y docs/25.

> **Qué está verificado y qué no.** Los workflows **no se ejecutaron en GitHub** (este directorio no es un repositorio git ni hay un remoto desde el que ejecutarlos). Lo que sí se ejecutó, en este equipo: `actionlint` sobre los dos workflows (0 errores), **cada gate por separado con el mismo comando que usa el CI**, y cada gate **en rojo a propósito** (§9). Lo que depende de GitHub —el login y la publicación en GHCR, la creación de issues, la caché `gha`, el cron, SonarCloud— está escrito pero **sin probar**. Los tiempos de los runners son **estimaciones**; los marcados *medido* son de este equipo.

## 0. Diferencias entre el requerimiento y el repositorio real

| El requerimiento dice | Repositorio real | Efecto en el pipeline |
| --- | --- | --- |
| `repositorio de referencia`, ramas `moduloN/claseM` | Directorio sin git; el nombre del repositorio es desconocido | Todo se deriva de `github.repository` y `github.repository_owner`; ningún nombre está escrito a mano. Las ramas de trabajo se cubren con `branches: ["**"]` |
| 650 unitarios y 148 de integración, ~43 s | **375 unitarios y 67 de integración**; `./mvnw test` ≈ 1 min 38 s y `-Pintegration verify` ≈ 3 min 58 s (medidos, equipo cargado) | Los pisos de tests del CI son 360 y 60, no 650/148 |
| Testcontainers con `postgres:17-alpine` y `rabbitmq:4-management-alpine` | `postgres:18-alpine`, `redis:7.4-alpine`, `rabbitmq:4.2-management` y `prom/prometheus:v3.0.1` (el IT de `promtool`) | El paso de precarga baja esas cuatro imágenes. Los IT usan los servicios de las variables `TEST_*` si existen y **si no, Testcontainers**: en el runner no hay variables, así que Testcontainers |
| `scripts/pii-log-gate.sh` vía `exec-maven-plugin` | **No existe.** El equivalente real es `NoSecretsInTestOutputListener`, que corre **dentro** de la suite (surefire y failsafe) y rompe el build si la salida contiene un secreto | No hace falta un paso aparte: está cubierto por «los tests pasaron» |
| `HexagonalArchitectureTest` | `ArchitectureTest` (corre con `./mvnw test`) | Es la invariante que el resumen de tests destaca |
| `OpenApiContractTest`; la brecha «`docs/api/openapi.yaml` puede quedar atrasado sin que ningún test falle»; `OpenApiDocumentDumpTest` | **No existen ni la brecha ni esas clases.** `PostgresPersistenceIT.runtimeOpenApiMatchesVersionedContractAndSwaggerIsAvailable` compara el documento generado con `docs/api/openapi.yaml` **(igualdad exacta de árboles JSON)** y escribe `target/generated-openapi.yaml`. El pom copia ese archivo al classpath | La brecha ya estaba cerrada, pero **sólo en el nivel de integración**: un push a una rama de trabajo (sólo unitarios) no la ve; el PR sí. El CI hace visible el motivo y entrega el archivo regenerado como artefacto (§3) |
| «Nada mide cobertura: el `pom.xml` no tiene JaCoCo» | **JaCoCo 0.8.13 ya estaba** (`prepare-agent` + `report` en `verify`), sin umbral | Se añadió el **gate** (`check`) y se midió la cobertura real: unitarios 82,1 % de líneas, unitarios + integración 96,1 % (96,2 % de líneas y 82,4 % de ramas en la corrida final, sin la clase de arranque: la base del gate) (§6) |
| `.sdkmanrc` fija el JDK | No hay `.sdkmanrc` | El JDK se fija en el workflow (`JAVA_VERSION=21`, Temurin) |

## 1. Disparadores: qué corre dónde y por qué

| Evento | Qué corre | Por qué |
| --- | --- | --- |
| `push` a una rama de trabajo | `unit` (≈ 2 min) | Retroalimentación rápida en cada empujón. No gasta Docker ni los escáneres: lo completo ya corre en el PR |
| `pull_request` hacia `main` | `test`, `static-analysis`, `dependencies` en paralelo → `image-build` | Es lo que decide el merge. `image-build` construye la imagen **sin publicarla** (sin permiso de escritura ni secretos) para que un Dockerfile roto no llegue a `main` |
| `push` a `main` o tag `vX.Y.Z` | lo mismo + `publish` (GHCR) + `sonar` | `publish` es el único trabajo con `packages: write` y existe sólo aquí |
| `schedule` diario | `dependencies` (OSV) | Enterarse de CVE nuevas cuando nadie empuja código |
| `schedule` lunes | además `image` (Trivy sobre la imagen publicada) | Sacar del camino crítico lo lento (§7) |
| `workflow_dispatch` | nivel completo (sin publicar) / escaneos | Prueba manual |

**Por qué un PR y un push a la misma rama no prueban el mismo commit.** El `push` prueba la **punta de la rama**. El `pull_request` prueba la **fusión** `refs/pull/N/merge`: la rama ya combinada con `main` en ese momento. Lo que acaba en `main` es lo segundo, así que la prueba completa vive en el PR; la del push es sólo una alerta temprana. Si `main` avanzó mientras tanto, un PR puede fallar con el código de la rama intacto, y ése es el aviso útil.

## 2. Tabla de etapas

Tiempos: **medido** = en este equipo (cargado); **est.** = estimación para un runner `ubuntu-24.04` de 2 vCPU.

| Etapa (trabajo) | Cuándo corre | Qué hace | Qué la hace fallar | Tiempo |
| --- | --- | --- | --- | --- |
| `unit` | push a rama de trabajo | `./mvnw test` (375 unitarios, incluye `ArchitectureTest` y el escáner de secretos) + resumen | Un test, menos tests **ejecutados** que `min.unit` (los omitidos no cuentan) o cualquier omitido (`config/test-floors.properties`) | 1:38 medido; 2-3 min est. |
| `test` | PR, main, tags, manual | Precarga 4 imágenes; `./mvnw -Pintegration verify` (375 unitarios + 67 IT con Testcontainers + JaCoCo `report` y `check`) + resumen + diff del contrato | Un test (incl. `ArchitectureTest` y el contrato OpenAPI), cobertura bajo el umbral, o menos de 360/60 tests | 3:58 medido (servicios ya levantados); 6-8 min est. |
| `static-analysis` | PR, main, tags, manual | `./mvnw compile spotbugs:check` | Un hallazgo nuevo de prioridad ≥ Media fuera de `config/spotbugs-exclude.xml` | 0:48 medido; 1,5-2,5 min est. |
| `dependencies` | PR, main, tags, manual, **diario** | `scripts/ci/dependency-scan.sh`: SBOM CycloneDX + comprobación contra `dependency:list` + OSV-Scanner + umbral | Una vulnerabilidad con CVSS ≥ 7,0 (o sin dato) fuera de `osv-scanner.toml`; **un SBOM que no coincide exactamente con `dependency:list` de runtime**; que OSV no declare haber escaneado tantos paquetes como componentes tiene el SBOM | 0:30 medido (SBOM ≈ 25 s, escaneo 4 s); 1-1,5 min est. |
| `image-build` | PR (tras los 3 gates) | Construye el `Dockerfile` sin publicar | El build (también: faltan `VERSION`/`REVISION`) | 5:12 en frío / 0:14-0:34 con caché de capas (medidos); 2-3 min est. con `type=gha` |
| `publish` | push a main/tag (tras los 3 gates) | Construye, publica en GHCR, **comprueba que la etiqueta `revision` de la imagen publicada es este commit** | El build, el push o la comprobación de la etiqueta | 3-4 min est. |
| `sonar` | push a main (tras `test`) | `sonar:sonar` con el XML de JaCoCo | Quality Gate de SonarCloud (informe, ver §6) | 2-3 min est.; **no ejecutado** |
| `dependencies` (programado) | diario 06:17 UTC | Igual que arriba + issue si falla | Igual | ≈ 1 min est. |
| `image` (programado) | lunes 06:47 UTC | Trivy sobre `ghcr.io/<repo>:main` (HIGH/CRITICAL, `.trivyignore`) + issue si falla | Una HIGH/CRITICAL fuera de `.trivyignore` | 24 s con la base en caché (medido); ≈ 9 min la primera descarga de la base (medido) |

**Presupuesto.** Camino completo de `push` a `main` (hasta la imagen publicada): `max(test, static-analysis, dependencies)` + `publish` ≈ 8 + 4 = **≈ 12 min est.; objetivo ≤ 15 min**. Un pull request hasta tener los tres gates: ≈ 8 min est.; con `image-build`, ≈ 11 min; **objetivo ≤ 12 min**. Por gate en el PR: unitarios+integración ≤ 10 min, SpotBugs ≤ 3, dependencias ≤ 2. **Por qué cada gate está en el PR y no en el programado:** SpotBugs y OSV cuestan ≈ 1-2 min y se ejecutan sin base local; Trivy cuesta ≈ 9 min en frío y ≈ 1 GB de base, por eso no está (§7).

**Qué se cachea y cómo se evita el desalojo.**

| Caché | Ruta | Clave | Acierta y se renueva |
| --- | --- | --- | --- |
| Repositorio Maven | `~/.m2/repository` (`actions/cache`, **una entrada por trabajo**) | `maven-<trabajo>-<hash de los pom.xml>` con `restore-keys` del mismo trabajo | Cada trabajo guarda su huella completa (con una clave compartida guardaba el primero en terminar y el resto restauraba una caché incompleta, docs/25 H7). Acierta mientras el pom no cambie; al cambiarlo parte de la caché anterior del mismo trabajo |
| Maven del wrapper | `~/.m2/wrapper` (`actions/cache`) | hash de `maven-wrapper.properties` | Ruta **distinta** de la anterior: no se desalojan. Se renueva al cambiar la versión de Maven |
| Capas de la imagen | `type=gha` de buildx | gestionada por buildx | La capa de dependencias sólo se rehace si cambia el `pom.xml` |
| Base de Trivy | **No se cachea** | — | El trabajo corre una vez por semana y la clave era la semana: nunca acertaba y escribía cientos de MB cada lunes (docs/25 H6). Se baja fresca (≈ 9 min medidos) fuera del camino crítico |

Ninguna clave usa `run_id` ni el SHA del commit (nunca acertarían) ni un valor fijo (nunca se renovarían). OSV no necesita caché: no tiene base local. Una caché sólo sirve si dos corridas comparten clave: por eso la base de Trivy, de uso semanal, no se cachea.

## 3. Resultados de los tests y las invariantes

- `scripts/ci/test-summary.py` lee `target/surefire-reports` y `target/failsafe-reports`, escribe una tabla en la página de la corrida y emite una anotación `::error` por cada fallo. Cuando se rompe una **invariante** la anotación lleva el motivo y qué hacer (*medido* con informes sintéticos, §9):
  - `ArchitectureTest` → «Arquitectura hexagonal rota: …mover la dependencia detrás de un puerto de `application/port/out`».
  - `PostgresPersistenceIT#runtimeOpenApiMatchesVersionedContractAndSwaggerIsAvailable` → «`docs/api/openapi.yaml` está atrasado respecto del código».
- **Builds rojos que no dejan ningún test fallido** (revisión del 2026-11-09). La primera versión del resumen sólo miraba los informes XML y, por eso, **no habría dicho nada** en dos casos: el **gate de cobertura** (falla en `jacoco:check`, después de que todos los tests pasaron) y el **escáner de secretos de la salida** (`NoSecretsInTestOutputListener` rompe la *sesión* de JUnit con un `AssertionError`, no un test). La tabla habría salido verde con la corrida en rojo. Ahora el workflow guarda la salida de Maven (`tee`, con `set -o pipefail` para no tapar su código de salida) y el script la lee con `--log`: reconoce *«Rule violated for bundle»* (y copia las líneas con los números: `lines covered ratio is 0.82, but expected minimum is 0.92`), el mensaje del escáner de secretos y `COMPILATION ERROR`; con `JOB_STATUS=failure` y ninguna causa reconocida avisa de que el build falló por algo que no es un test. *Medido* con el log **real** del gate de cobertura (§9).
- **Pisos de tests** (`config/test-floors.properties`: `min.unit=360`, `min.it=60`, `max.skipped=0`): cuentan los tests **ejecutados**, no los que aparecen en los informes. Un test omitido (`assumeTrue`, `@Disabled`, Docker ausente) no ha probado nada: antes contaba como ejecutado y el IT que valida las 23 alertas podía desaparecer en silencio (docs/25 H3). El archivo es el mismo para el CI y para quien reproduce en local. Se suben al crecer la suite y no se bajan sin justificarlo.
- **Contrato OpenAPI atrasado.** Si el IT falla, el CI muestra el `diff -u` entre `docs/api/openapi.yaml` y `target/generated-openapi.yaml` en el resumen, y sube ese archivo como artefacto `diagnostico-tests`. Corrección: copiarlo sobre `docs/api/openapi.yaml`, revisar el diff y subir la versión del contrato.

## 4. Gestión de secretos

| Secreto | Para qué | Dónde se configura | Si falta |
| --- | --- | --- | --- |
| `GITHUB_TOKEN` | Iniciar sesión en GHCR (`publish`, `image`), abrir issues (`scheduled-scans`) | **Automático**: lo crea GitHub por corrida y expira al terminar; los permisos (`packages: write`, `issues: write`) se declaran por trabajo | No puede faltar. En un fork recibe permisos de sólo lectura: por eso ningún gate de PR lo necesita |
| `SONAR_TOKEN` | Publicar el análisis en SonarCloud | Repositorio → Settings → Secrets and variables → Actions | Con la **variable** de repositorio `SONAR_ENABLED=true`, el trabajo `sonar` **falla** con un mensaje claro si falta el secreto; sin la variable figura **omitido** (ya no termina en verde sin haber analizado nada, docs/25 H10). Ningún gate cambia |

No hay credencial de registro de larga duración (nada de usuario y contraseña de Docker Hub). Ningún secreto aparece en un `run:`: `SONAR_TOKEN` entra por **variable de entorno** (la línea de comandos de un proceso es visible con `ps`), `docker/login-action` recibe el token por su propia entrada, y ningún paso activa `set -x`. Los valores por contexto de GitHub (`github.ref_name`, números de PR) se pasan por `env:` y no se interpolan dentro del script.

## 5. Registro de imágenes y etiquetado

**Elegido: GitHub Container Registry (`ghcr.io`).**

| Registro | Capa gratuita (de memoria, **no verificada en esta sesión**) | Por qué se descarta / se elige |
| --- | --- | --- |
| **GHCR** | Imágenes públicas sin costo; privadas con cuota gratuita | **Elegido**: se autentica con el `GITHUB_TOKEN` de la corrida (sin credencial de larga duración), el paquete queda ligado al repositorio y hereda sus permisos |
| Docker Hub | Un repositorio privado; límite de descargas anónimas | Exige un token personal guardado como secreto (larga duración) |
| Quay.io | Repositorios públicos gratuitos | Exige un robot token como secreto |
| ECR / Artifact Registry / ACR | Requiere cuenta de nube (generalmente con facturación) | Mucha más superficie (cuentas, roles) para el alcance de este paso |

**Etiquetas publicadas** (`docker/metadata-action`, con `latest=false`):

| Etiqueta | Cuándo | Para qué |
| --- | --- | --- |
| `sha-<40 caracteres>` | siempre | **La referencia inequívoca**: identifica un commit y no se vuelve a escribir |
| `main` | push a main, **sólo si el commit es la punta actual de `main`** | Etiqueta móvil: «lo último de main». La usa el escaneo semanal. Ya no retrocede al re-ejecutar una corrida vieja (docs/25 H9). **No** es una referencia estable |
| `X.Y.Z` y `X.Y` | tag `vX.Y.Z` **cuyo commit ya está en `main`** | Versión semántica. Un tag sobre una rama sin integrar **falla** el trabajo `publish` (docs/25 H1) |
| *(ninguna `latest`)* | — | Sin versión identificable no hay forma de saber de qué commit salió un artefacto |

La referencia **más** inequívoca es el **digest** (`ghcr.io/<repo>@sha256:…`), que el paso final imprime en el resumen. Además la imagen lleva `org.opencontainers.image.revision` (el SHA completo) y `service.version` en cada línea de log (`SERVICE_VERSION` = `X.Y.Z` o `main-<12 caracteres del SHA>`). El propio trabajo **comprueba**, después de publicar, que la etiqueta `revision` de la imagen por digest es `github.sha`; si no, falla.

## 6. Configuración de cobertura y de los gates

| Gate | Dónde vive la configuración | Qué rompe | Sobre qué código | Falso positivo / excepción |
| --- | --- | --- | --- | --- |
| **Tests + invariantes** | `src/test` | Cualquier test | Todo | — (un test no se «excepciona»: se corrige o se borra con justificación) |
| **Cobertura JaCoCo** | `pom.xml`, perfil `integration`, ejecución `coverage-gate` | Líneas < **92 %** o ramas < **78 %** (BUNDLE) | Todo `src/main` **menos** `ReservationsApplication` (sin lógica) | No hay lista de exclusiones por clase más allá de la anterior; subir cobertura o justificar en el pom |
| **SpotBugs** | `pom.xml` (esfuerzo Max, umbral Medium) + `config/spotbugs-exclude.xml` | Hallazgo nuevo de prioridad Media o Alta | Todo `src/main` | `config/spotbugs-exclude.xml`, con clase y método y un motivo escrito |
| **Dependencias (OSV)** | `scripts/ci/dependency-scan.sh` (`OSV_FAIL_CVSS`, 7,0) + `osv-scanner.toml` | CVSS ≥ 7,0 **o sin dato** | Las dependencias **resueltas** de runtime (132 componentes) | `osv-scanner.toml`: `id`, `reason` y **`ignoreUntil`** (caduca) |
| **Imagen (Trivy)**, programado | `.trivyignore` | HIGH o CRITICAL | La imagen publicada: Alpine, JRE y `.jar` | `.trivyignore`: `ID exp:fecha` con su motivo |
| **SonarCloud**, informe | `pom.xml` (`sonar.*`) y el Quality Gate **en el servidor de Sonar** | Quality Gate (sólo deja main en rojo) | Código nuevo, según el gate del servidor | En la interfaz de Sonar; **no es reproducible con un comando local**, por eso no es un gate |

**Cómo se mide la cobertura sobre las dos fases.** `jacoco:prepare-agent` fija la propiedad `argLine`, que **surefire y failsafe** pasan a sus JVM; ambos acumulan en el **mismo** `target/jacoco.exec`, y `report` y `check` corren en `verify`. Por eso es un único trabajo (`test`): dos trabajos obligarían a fusionar archivos `.exec`. El gate vive en el perfil `integration` porque sólo allí corren los IT: sin él la medición sería la de los unitarios.

*Medido* (2026-11-09), sobre las mismas clases:

| | Líneas | Ramas | `adapter.out.persistence` | `adapter.out.messaging` | `adapter.in.messaging` |
| --- | --- | --- | --- | --- | --- |
| Sólo unitarios | 82,1 % | 73,5 % | 48,2 % | 37,7 % | 54,3 % |
| Unitarios + integración | **96,1 %** | **82,5 %** | **97,7 %** | **95,1 %** | **97,1 %** |

(La corrida final con el gate activo midió 96,2 % de líneas y 82,4 % de ramas **sin** la clase de arranque, que es la base sobre la que juzga el gate; la tabla incluye todas las clases.)

Los umbrales dejan ≈ 4 puntos de margen bajo lo medido. **Se suben, nunca se bajan.** Con datos de sólo unitarios el gate **falla** (comprobado, §9).

**Salida correcta cuando un gate falla:** reproducirlo en local con el comando de §9 (mismo umbral, mismas exclusiones), corregirlo y empujar. **Nunca** editar el YAML del workflow para relajarlo: el umbral y las excepciones están en el archivo del gate precisamente para que se discutan en una revisión, con su motivo.

## 7. Escáner de dependencias

| | **OSV-Scanner v2.7.1 (elegido)** | **Trivy / OWASP Dependency-Check (huella o base local)** |
| --- | --- | --- |
| Cómo identifica | Coordenadas `groupId:artifactId:versión` del SBOM (aquí, 132 componentes **resueltos**, con las versiones que fijan las propiedades del pom) | Trivy: coordenadas **y** huella de cada `.jar` dentro de la imagen y paquetes del SO. Dependency-Check: nombres de archivo y metadatos (CPE) |
| Base de datos | Consulta la API pública de OSV: **nada que descargar** | Trivy: **≈ 951 MiB** + una base de Java, **≈ 3,1 GB** en disco, ≈ 9 min la primera descarga (medidos). Dependency-Check: copia local de la NVD (**no medido** aquí; conocido por ser lenta y pedir una clave de API) |
| Tiempo | **4 s** el escaneo y ≈ 30 s con el SBOM (medidos) | **24 s** con la base ya en caché (medido); minutos en frío |
| Resultado medido (sobre árboles de **distinto momento**: no es una comparación directa) | **Después** de remediar: 4 vulnerabilidades: 2 críticas (`spring-webmvc`) y 2 medias (`commons-lang3`, `log4j-api`). **No se midió OSV antes** de remediar | Sobre la imagen **antes** de remediar: 22 HIGH/CRITICAL; **después**: 2 (las mismas `spring-webmvc`; las 2 medias no aparecen porque el umbral de Trivy era HIGH). En lo que ambos miraron **después**, coinciden |
| Ruido | Sin falsos positivos por nombre de archivo (medido: cada hallazgo es una coordenada real) | Trivy: **no se midió ruido** (coincidió con OSV). El ruido es propio de las herramientas que identifican por nombre de archivo o CPE, como Dependency-Check (**no medido aquí**) |
| Punto ciego | **No ve** un `.jar` embebido dentro de otro, ni los paquetes del sistema operativo de la imagen (Alpine, JRE) | — |

**Dónde queda cubierto el punto ciego.** En el escaneo **programado semanal de la imagen publicada con Trivy** (`scheduled-scans.yml`, trabajo `image`): ve los `.jar` de la imagen y los paquetes de Alpine. **No se declara cubierto por el escáner rápido**: mientras corre OSV en cada PR, lo embebido y el sistema operativo sólo se revisan una vez por semana. Resultado de la última medición: 0 vulnerabilidades en los paquetes de Alpine. **Hoy el punto ciego está vacío en esta imagen**, y se comprobó: el `app.jar` de la imagen (jar por capas, sólo clases) **no contiene ninguna entrada `.jar`** (`unzip -l /app/app.jar | grep -i "\.jar$"` sólo devuelve la cabecera del listado). El riesgo existiría si alguien volviera a empaquetar un fat-jar o metiera librerías dentro de otras.

**Por qué el escáner lento no está en el PR:** ≈ 9 min en frío y ≈ 1 GB de base en cada pull request no se justifica cuando la parte que cubre (SO y embebidos) cambia con la base de la imagen, no con cada commit. Eso es una decisión distinta de «no correrlo».

**Umbral y falsos positivos.** CVSS ≥ 7,0 rompe (HIGH y CRITICAL); las medias se informan sin romper. OSV-Scanner devuelve 1 ante cualquier hallazgo sin distinguir gravedad, por eso el umbral lo aplica `scripts/ci/evaluate-osv.py`. Un falso positivo o una deuda sin corrección se registra en `osv-scanner.toml` con motivo y **fecha de caducidad**. Hoy hay dos: `spring-webmvc 6.2.19` (la corrección sólo existe en 7.0.9; 6.2.19 es la última de la rama), caducan el 2026-12-31 y **no se evaluó si son alcanzables**. Las dos medias (`commons-lang3` 6,5 y `log4j-api` 6,3) quedan como informe.

**A quién le llega lo programado.** Correo de «workflow fallido» al último usuario que tocó el `cron`; además un **issue** con la etiqueta `seguridad-programada` que menciona al dueño del repositorio (sin duplicados: comenta el abierto) y que **se cierra solo** cuando el escaneo vuelve a pasar. Límite de GitHub: los workflows programados se desactivan tras 60 días sin actividad en el repositorio.

## 8. Topología de los gates

```
push a rama de trabajo:  unit ─────────────────────────────────────────────► (informe de la rama)

pull request:   test ───────┐
                static ─────┼──► image-build ──► (sin publicar)
                dependencies┘
push a main/tag: test ───────┐
                 static ─────┼──► publish ──► GHCR
                 dependencies┘
                 test ──► sonar (informe)         programado: dependencies (diario) · image/Trivy (lunes)
```

| Gate | ¿Impide publicar la imagen? | ¿Impide mergear el PR? | Observación |
| --- | --- | --- | --- |
| Tests + invariantes + pisos | **Sí** (`needs`) | Sólo si `test` es un *required status check* de la rama `main` (Settings → Branches) | **Esa configuración no se puede hacer desde un archivo**: sin ella los gates son avisos |
| Cobertura (dentro de `test`) | **Sí** | Igual | |
| SpotBugs | **Sí** | Igual | |
| OSV (dependencias) | **Sí** | Igual | |
| `image-build` | n/a | Igual | Un Dockerfile roto frena el PR |
| SonarCloud | **No** | **No** | **Es un informe.** Deja la corrida de main en rojo si falla su Quality Gate, pero no frena nada |
| Trivy semanal | **No** | **No** | **Es un informe** con alerta (issue): detecta lo que aparece después de publicar |
| Dependabot | n/a | n/a | Abre PR que el CI prueba |

Nombres de los *required status checks* a marcar: `Unitarios + integración + cobertura`, `Análisis estático (SpotBugs)`, `Vulnerabilidades en dependencias (OSV)` y `Imagen (construir sin publicar)`.

## 9. Comandos y verificaciones

**Reproducir cada gate a mano (mismo umbral, mismas exclusiones que el CI):**

| Gate | Comando |
| --- | --- |
| Unitarios + arquitectura | `./mvnw test` |
| Unitarios + integración + cobertura | Linux/CI con Docker: `./mvnw -Pintegration verify` (Testcontainers). En este equipo: `powershell -File ./scripts/docker-dev.ps1 Test` (usa los servicios de compose) |
| Resumen y pisos | `./mvnw -Pintegration verify 2>&1 \| tee maven.log; JOB_STATUS=failure python scripts/ci/test-summary.py --log maven.log` (los pisos salen de `config/test-floors.properties`) |
| SpotBugs | `./mvnw -Djacoco.skip=true compile spotbugs:check` |
| Dependencias | `bash scripts/ci/dependency-scan.sh` (umbral: `OSV_FAIL_CVSS=7.0`) |
| Imagen | `docker build -t flight-reservations:local --build-arg VERSION=0.0.1-SNAPSHOT --build-arg REVISION=$(git rev-parse HEAD) .` |
| Trivy (programado) | comandos de [docs/23](23-auditoria-imagen.md) §2, H2 |
| Sintaxis de los workflows | `docker run --rm -v "$PWD:/repo" -w /repo rhysd/actionlint:1.7.7 .github/workflows/ci.yml .github/workflows/scheduled-scans.yml` |

**Confirmar que el pipeline falla a propósito.** *Ejecutado aquí* (cada gate en rojo):

| Gate | Cómo se forzó | Resultado medido |
| --- | --- | --- |
| Tests / invariantes | `test-summary.py` sobre informes sintéticos con `ArchitectureTest` y el IT del contrato rotos | Dos anotaciones `::error` con el motivo y qué hacer |
| Suite que no corre | Informes reales de unitarios, sin los de integración, con piso 60 | `Tests no ejecutados`, código 1 |
| Cobertura | `./mvnw -o -Pintegration jacoco:check@coverage-gate` con los datos de sólo unitarios | `Rule violated for bundle … lines covered ratio is 0.82, but expected minimum is 0.92` y `branches … 0.73 … 0.78`, código 1 |
| Cobertura, **visible en el resumen** | El log real anterior pasado a `test-summary.py --log` con `JOB_STATUS=failure` (tests verdes) | Anotación «Gate de cobertura» con las dos líneas de la regla |
| Escáner de secretos | Log con el mensaje real del `AssertionError` de `NoSecretsInTestOutputListener` | Anotación «El escáner de secretos de la salida de la suite encontró datos» con la categoría y el desplazamiento |
| Build rojo sin causa | Log sin marcadores y `JOB_STATUS=failure` | «Build rojo sin causa identificada» |
| SpotBugs | Sin `config/spotbugs-exclude.xml` | 55 hallazgos, código 1; con el archivo: 0, código 0 |
| Dependencias | Informe sin las excepciones con umbral 7,0 / el informe real con umbral 6,0 | Código 1 en ambos; con excepciones y 7,0: código 0 |

*En GitHub (pendiente, hay que hacerlo una vez subido el repositorio):* crear una rama `prueba/fallo`, romper un test o añadir `import org.springframework.stereotype.Component;` a una clase de `domain`, abrir un PR y comprobar que `test` queda en rojo con la anotación de la invariante y que `image-build` queda **omitido** (no «verde»), y que `publish` ni aparece.

**De qué commit salió una imagen publicada:**

```bash
docker pull ghcr.io/<dueño>/<repo>@sha256:<digest-del-resumen>
docker image inspect --format '{{ index .Config.Labels "org.opencontainers.image.revision" }}' ghcr.io/<dueño>/<repo>@sha256:<digest>
docker buildx imagetools inspect ghcr.io/<dueño>/<repo>:sha-<sha-del-commit>   # el digest de la etiqueta sha- es el de la imagen
docker run --rm --entrypoint printenv ghcr.io/<dueño>/<repo>@sha256:<digest> SERVICE_VERSION
```

## 10. Limitaciones y pendientes

| Limitación | Detalle |
| --- | --- |
| Workflows sin ejecutar en GitHub | Verificados con `actionlint` y con cada gate por separado; el resto es lectura. Los SHA de las acciones salen de `git ls-remote` el 2026-11-09 (commit al que apunta la etiqueta, desreferenciada); `actionlint` no valida todos los parámetros de las versiones más nuevas |
| *Required status checks* | Se configuran en GitHub, no en un archivo: hasta entonces los gates avisan pero no impiden mergear |
| Imágenes de Docker en los scripts | `osv-scanner` y `trivy` están fijados por versión y digest en `dependency-scan.sh` y `scheduled-scans.yml`; Dependabot no los actualiza (no sabe leer esos archivos): se revisan a mano |
| SonarCloud | No ejecutado; gratuito sólo para repositorios públicos (no verificado aquí); su Quality Gate vive en el servidor |
| Cobertura combinada | Medida con `docker-dev.ps1 Test`; en el runner los IT usan Testcontainers: la cobertura debería coincidir, **no se verificó** |
| Dos CVE críticas de `spring-webmvc` | En `osv-scanner.toml` y `.trivyignore` hasta 2026-12-31 |
| Bit de ejecución | Un archivo subido desde Windows puede quedar sin permiso de ejecución. Los workflows llaman al escáner con `bash scripts/ci/dependency-scan.sh` por eso, pero **llaman a `./mvnw` directamente**: antes del primer push comprobar `git ls-files -s mvnw` (debe empezar por `100755`; si no, `git update-index --chmod=+x mvnw`) |
| Cobertura de la rama `unit` | Un push a una rama de trabajo no ve el contrato OpenAPI ni la cobertura (sólo unitarios); el PR sí. Es la contrapartida de la retroalimentación rápida, ya declarada en §1 |
