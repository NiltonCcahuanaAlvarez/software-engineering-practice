# 23 — Auditoría de la imagen: tamaño, privilegios, secretos y capas

Etapa: revisión. Fecha: 2026-11-09. Entrada: [`Dockerfile`](../Dockerfile), [`.dockerignore`](../.dockerignore), el servicio `reservations` de [`compose.yaml`](../compose.yaml) y la imagen `flight-reservations:local` construida con ellos (`sha256:c275ea9dcaef…`, Docker 29.9.2).
Este paso **identifica y ordena**: no corrige nada. Cada hallazgo apunta a una línea, una capa o la salida de un comando que se ejecutó en este equipo; lo que no se pudo medir está marcado.

## 0. Diferencias entre el requerimiento y el repositorio real

El requerimiento describe un repositorio un poco distinto. Se audita el real; esto cambia el alcance de varios puntos:

| El requerimiento dice | Repositorio real | Consecuencia para la auditoría |
| --- | --- | --- |
| `.env` real con `DB_PASSWORD`, `PII_ENCRYPTION_KEY`, … en la raíz | **No existe un `.env`** en el repositorio ni la aplicación lo lee (no hay `spring.config.import`) | El riesgo «el `.env` entra y se lee» no es explotable hoy; sí lo es la **defensa que no funciona** (H1) |
| `SECURITY_DEV_TOKENS=true`, `JWT_DEV_SECRET`, `PII_ENCRYPTION_KEY` por defecto | **No existen** (`grep` de `dev-only`, `hmac`, `DEV_TOKENS`, `PII_ENCRYPTION` en `src/main`: cero resultados). Los tokens son JWT de un emisor OIDC; sin emisor se rechazan todos | Se audita el equivalente real: qué valores de desarrollo siguen activos (H3) |
| `application.yml`, `API_DOCS_ENABLED`/`SWAGGER_UI_ENABLED` en `true` | `application.properties`; springdoc encendido por defecto, y `API_DOCS_ENABLED` sólo existe en el perfil `prod` | Medido: sin perfil, Swagger responde **401**, no 200 (H3) |
| Apagado elegante de 25 s | 15 s | Se prueba contra 15 s |
| Sondas `liveness/readiness` ya habilitadas | No lo estaban (se habilitaron en la etapa 22) | Medido: ahora responden `UP` |

## 1. Tabla de hallazgos

Ordenados por severidad. Los de secretos y privilegios son «máxima» por defecto; ninguno de privilegios resultó fallido (ver §6, «lo que está bien»).

| # | Hallazgo | Categoría | Evidencia | Impacto | Severidad |
| --- | --- | --- | --- | --- | --- |
| **H1** | Los patrones de secretos del `.dockerignore` **sólo valen en la raíz**: `*.pem`, `*.p12`, `*.key`, `*.jks`, `*.crt`, `*.pfx`, `.env`, `*.log`, `*.hprof`, `*.iml` no excluyen nada dentro de subdirectorios; `id_rsa` y `credentials.json` no están en ninguna regla | secretos / contexto | `.dockerignore` líneas 9-24. Contexto de prueba con señuelos: entraron **13 de 13** archivos anidados (`src/main/resources/k.p12`, `…/sub/id.key`, `…/.env`, `…/s.jks`, `…/id_rsa`, `…/credentials.json`…). Sólo el `.env` de la **raíz** se excluyó | `COPY src/main` (Dockerfile:33) los mete en el jar y, por tanto, en la imagen que se publica en un registro. El archivo **parece** proteger contra esto y no lo hace: es peor que no tenerlo | **Alta** (máxima por categoría; hoy no hay ninguna credencial real en el árbol) |
| **H2** | La imagen publica **22 vulnerabilidades HIGH/CRITICAL (8 críticas)** en sus dependencias Java; 0 en los paquetes de Alpine | imagen base / dependencias | Trivy 0.58.1, base de datos del 2026-11-09: `tomcat-embed-core 10.1.55` (5 críticas + 1 alta; corregido en 10.1.56-10.1.59), `netty-handler 4.1.135` (crítica), `spring-webmvc 6.2.19` (2 críticas; el escáner sólo lista la corrección 7.0.9), `jackson-core/databind 2.21.4` (5 altas; 2.21.7), `amqp-client 5.25.0` (4 altas; 5.34.0), `httpcore5(-h2) 5.3.6` (2 altas), `netty-codec` (1), `postgresql 42.7.11` (1) | Cualquiera que extraiga la imagen del registro obtiene la lista. No se evaluó la explotabilidad de cada una en esta aplicación (el escáner no la determina) | **Alta** |
| **H3** | Sin `SPRING_PROFILES_ACTIVE=prod`, la imagen arranca **con valores de desarrollo y nada se niega**: contraseña de base `reservations_dev` por omisión, `ENVIRONMENT=local`, `SERVICE_VERSION=dev`, sin clave de `actorRef` (sólo un aviso), HTTP sin TLS, springdoc encendido | configuración por defecto | `application.properties:26` (`${DB_PASSWORD:reservations_dev}`) y `:71`; el jar lo contiene (`unzip -p app.jar application.properties`). Medido: arranca `healthy` en 21 s con `No active profile set, falling back to 1 default profile`; el log trae `actor-ref-key no está configurada`. La protección (`ProductionSecurityGuard`) sólo existe bajo `@Profile("prod")` | Un despliegue al que se le olvidó el perfil funciona «bien» y degradado en silencio. **Atenuantes medidos:** Swagger y `/v3/api-docs` responden 401, `/actuator/health` en la API 404, el 9090 no es alcanzable desde fuera, sin emisor OIDC todo token se rechaza | **Media** |
| **H4** | `HEALTHCHECK --start-period=60s` es **menor que el arranque medido** con recursos de capa gratuita | señales / arranque | Dockerfile:87. Con `--cpus 1 -m 512m`: `Started … in 90.621 seconds` y el contenedor figuró `unhealthy` a los ~66 s (equipo cargado). Con límites holgados arrancó `healthy` en ~21 s. La primera migración de Flyway sobre una base vacía **no se midió** (la base de compose ya estaba migrada) | En Docker/compose un arranque lento se marca `unhealthy` y `depends_on: service_healthy` o un reinicio automático pueden actuar sobre una aplicación que sólo estaba arrancando | **Media** |
| **H5** | La imagen **no dice de qué commit salió**: `REVISION` vale `unknown` si nadie lo pasa y compose etiqueta `flight-reservations:local` | reproducibilidad / trazabilidad | Dockerfile:51; `docker image inspect … .Config.Labels` → `"org.opencontainers.image.revision":"unknown"`; `compose.yaml` `image: flight-reservations:${SERVICE_VERSION:-local}` | Sin versión identificable no hay forma de saber qué código corre un artefacto publicado | **Media** |
| **H6** | **Nadie se entera de CVE nuevas**: bases fijadas por digest (bien) sin ningún mecanismo que avise o actualice, y el repositorio no tiene escáner ni `.github/` | imagen base | Dockerfile:14-15; `ls .github` → no existe. H2 es la prueba de que el árbol ya está desactualizado | Un digest fijado congela también los parches: la imagen envejece sin que nada lo señale | **Media** |
| **H7** | **Dos builds del mismo commit producen jars con hash distinto**, y el build depende de un repositorio ajeno que responde 401 | reproducibilidad | Dos `mvnw clean package` seguidos en la misma imagen de build: `sha256 b74bf14c…` ≠ `71b9e959…` (el `pom.xml` no define `project.build.outputTimestamp`). `~/.m2` del build contiene marcadores `.lastUpdated` de `maven.pkg.github.com/flyway/flyway-community-db-support` (repositorio que declara `flyway-core`), que contesta 401 | El comportamiento es el mismo, el digest de la imagen no: no se puede verificar una imagen reconstruyéndola. Cada build intenta contactar un tercero sin credenciales | **Media** |
| **H8** | La base trae paquetes y herramientas que una API headless no usa | peso / superficie | `apk info`: 73 paquetes, entre ellos `gnupg`, `gpg-agent`, `gpgsm`, `apk-tools`, `openssl`, `sqlite-libs`, `fontconfig`, `ttf-dejavu`, `freetype`; capa de 37,9 MB (`apk add … fontconfig ttf-dejavu gnupg …`). El JRE incluye `jwebserver`, `jrunscript`, `rmiregistry`, `jfr` | Trivy no reporta CVE en ellos hoy (0 en Alpine); es superficie y peso sin función. El usuario no es root, así que `apk add` no es posible | **Baja** |
| **H9** | El jar lleva el perfil `local` y el Swagger UI aunque en producción no se usen | configuración por defecto | `application-local.properties` dentro del jar; `swagger-ui-5.32.2.jar` en `/app/lib` (120 librerías). `SPRING_PROFILES_ACTIVE=local` haría públicas las rutas de documentación y escribiría `logs/reservations.json` | Habilitar por error un perfil de desarrollo en producción es una variable de entorno | **Baja** |

## 2. Tabla de detección

Todos los comandos se ejecutaron en este equipo (en Git Bash anteponer `MSYS_NO_PATHCONV=1` a los que llevan rutas `/…`).

| # | Comando que lo expone | Resultado si está bien | Resultado si está mal (medido) |
| --- | --- | --- | --- |
| H1 | Crear un directorio de prueba con el `.dockerignore` y señuelos anidados (`src/main/resources/k.p12`, `…/sub/id.key`, `…/.env`, `id_rsa`, `credentials.json`), construir `FROM alpine / COPY . /ctx` y `docker run --rm <img> find /ctx -type f` | Ninguno de los señuelos aparece | **Aparecen 13 de 13** |
| H2 | `docker save flight-reservations:local -o image.tar` y `docker run --rm -v "$PWD/image.tar:/image.tar:ro" -v trivy-cache:/root/.cache aquasec/trivy:0.58.1 image --input /image.tar --severity HIGH,CRITICAL --scanners vuln --exit-code 1` | `Total: 0` y código 0 | `Total: 22 (HIGH: 14, CRITICAL: 8)`, código 1 |
| H3 | `docker run -d --network <red de compose> -e DB_URL=… -e DB_USER=… -e DB_PASSWORD=… flight-reservations:local` **sin** `SPRING_PROFILES_ACTIVE` y `docker logs` | Se niega a arrancar sin los ajustes de producción | Arranca `healthy` con `No active profile set, falling back to 1 default profile` y `actor-ref-key no está configurada` |
| H4 | `docker run -d -m 512m --cpus 1 … ; docker inspect --format '{{.State.Health.Status}}'` en bucle y `docker logs … \| grep Started` | `healthy` antes de que termine el arranque | `unhealthy` a los ~66 s con `Started … in 90.621 seconds` |
| H5 | `docker image inspect flight-reservations:local --format '{{json .Config.Labels}}'` | `revision` = SHA de 40 caracteres | `"revision":"unknown"` |
| H6 | `ls .github/workflows` ; `git log` del `Dockerfile` | Hay un escaneo programado y una forma de actualizar los digests | El directorio no existe |
| H7 | En una imagen de la etapa `build`: `./mvnw -q clean package -Dmaven.test.skip=true && sha256sum target/*.jar` dos veces; `grep -rl maven.pkg.github.com /root/.m2` | El mismo hash; sin marcadores de repositorios ajenos | Dos hashes distintos; marcadores `.lastUpdated` de `maven.pkg.github.com` |
| H8 | `docker run --rm --entrypoint sh flight-reservations:local -c 'apk info; ls /opt/java/openjdk/bin'` | Sólo lo que la aplicación usa | 73 paquetes con `gnupg`, `apk-tools`, `openssl`, fuentes; herramientas `jwebserver`, `jrunscript` |
| H9 | `docker run --rm --entrypoint sh flight-reservations:local -c 'unzip -l /app/app.jar \| grep -E "application-local\|swagger-ui"; ls /app/lib \| grep swagger-ui'` | Sin perfil de desarrollo en el artefacto | `application-local.properties` y `swagger-ui-5.32.2.jar` presentes |

## 3. Medición de la imagen

| Dato | Medido | Comando |
| --- | --- | --- |
| Sistema de archivos | **281 MiB** (suma de capas 294,5 MB) | `docker run --rm --entrypoint sh <img> -c 'du -sxm /'` |
| `docker images` informa | 443 MB (la diferencia con las capas **no se pudo conciliar**; se usa la suma de capas) | `docker images flight-reservations` |
| Objetivo declarado (docs/22 §6) | ≤ 300 MB de sistema de archivos → **cumple** | — |
| Capas (de abajo arriba) | Alpine 9,09 MB · paquetes del JRE 37,9 MB · JRE 165 MB · usuario 32,8 kB · **dependencias 82,1 MB** · loader 4,1 kB · snapshots 4,1 kB · **clases de la aplicación 373 kB** | `docker history <img> --format '{{.Size}}\t{{.CreatedBy}}'` |
| Reparto | Base 212 MB (72 %), dependencias 82 MB (28 %), código 0,4 MB | — |
| Librerías en `/app/lib` | 120; las mayores: hibernate-core 12,1 MB, byte-buddy 9,0 MB, tomcat-embed-core 3,7 MB | `ls -S -l /app/lib` |
| Costo del escáner (información) | La base de Trivy pesó **≈ 951 MiB** (más su base de Java); el caché en disco ocupó **≈ 3,1 GB**; la primera descarga tardó ≈ 9 min; un escaneo posterior con la base en caché, **24 s** | `du -sm trivy-cache` |

## 4. Inventario de lo que la imagen contiene y no debería

| Archivo o directorio | Por qué llegó ahí | Cómo se excluye |
| --- | --- | --- |
| Cualquier clave, certificado o `.env` **anidado** en `src/main` (hoy ninguno existe; H1) | Patrones del `.dockerignore` sin `**/` | Patrones con `**/` y lista ampliada |
| `gnupg`, `gpg-agent`, `gpgsm`, `apk-tools`, `openssl`, `sqlite-libs` (base) | `apk add` de la imagen `eclipse-temurin` | Otra base más pequeña, o eliminar en la capa de ejecución |
| `fontconfig`, `ttf-dejavu`, `freetype` | Misma capa de la base (AWT/fuentes) | Ídem |
| `jwebserver`, `jrunscript`, `rmiregistry`, `jfr` | Vienen con el JRE de Temurin | Un runtime recortado (`jlink`), descartado en la etapa 22 |
| `application-local.properties` | Está en `src/main/resources` | Moverlo fuera del artefacto o no empaquetarlo |
| `swagger-ui-5.32.2.jar` y `webjars-locator-lite` | Dependencia de `springdoc-openapi-starter-webmvc-ui` | Perfil de Maven que lo omita; hoy sólo lo apaga una propiedad |
| `byte-buddy`, `aspectjweaver` (11 MB) | **Sí** hacen falta (Hibernate / Spring AOP): se lista para que conste que se revisó | No aplica |

## 5. Mitigación propuesta por hallazgo (sin código)

| # | Mitigación |
| --- | --- |
| H1 | Reescribir las reglas con prefijo `**/` y añadir `id_rsa*`, `credentials*.json`, `service-account*.json`, `*.secret`; mantener el test de señuelos como comprobación (el comando de H1 pasa a ser un test del pipeline) |
| H2 | Subir Spring Boot al último parche 3.5.x y fijar con propiedades las versiones de Tomcat, Jackson, Netty, httpcore5, `amqp-client` y `postgresql` que ya tienen corrección; repetir el escaneo. Revisar aparte las dos críticas de `spring-webmvc` (sólo se corrigen en 7.x según el escáner: puede ser un falso positivo de rama). Registrar lo que no se pueda corregir en un archivo de excepciones con motivo y fecha |
| H3 | Hacer que la imagen falle de forma cerrada: validar al arrancar los mismos mínimos de `prod` (o activar `prod` por defecto en la imagen) para que olvidar el perfil sea un error y no un modo degradado |
| H4 | Subir `--start-period` por encima del arranque medido con margen (≥ 120 s) o sustituirlo por la sonda de arranque del orquestador; medir el primer arranque con migraciones sobre una base vacía |
| H5 | Pasar `REVISION` (SHA) y `VERSION` como argumentos obligatorios del build y etiquetar la imagen con el SHA; que el pipeline sea quien lo haga |
| H6 | Escaneo programado de la imagen publicada y de las dependencias, y una herramienta que proponga las actualizaciones de digest y de dependencias (etapa 24) |
| H7 | Definir `project.build.outputTimestamp` en el `pom.xml` para un jar determinista; evitar el repositorio de GitHub Packages de Flyway (exclusión o repositorio espejo) |
| H8 | Evaluar una base más pequeña o recorte del JRE, sabiendo lo que cuesta (docs/22 §3); es de las últimas en la lista |
| H9 | Excluir `application-local.properties` del artefacto de producción y, si se quiere, el UI de Swagger mediante un perfil de Maven |

## 6. Lo que está bien (comprobado, no se lista como hallazgo)

| Punto | Evidencia |
| --- | --- |
| No corre como root | `id` → `uid=10001(app) gid=10001(app)`; `ps` → `PID 1 app java …`; `USER` (Dockerfile:91) está **después** de todo lo que necesitó root |
| Escritura sólo donde hace falta | `touch /app/x` → `Permission denied`; `/tmp` escribible; arranca `healthy` con `--read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges` |
| Sin herramientas de build | `which javac mvn git curl` vacío; `find / -name "*.java" -o -name pom.xml -o -name mvnw` vacío; sólo `java jfr jrunscript jwebserver keytool rmiregistry` |
| Sin secretos en capas | `docker history --no-trunc` no muestra `ENV` ni argumentos sensibles; la única coincidencia de `key` es `--keyserver` de la verificación GPG del JDK de la base; el contexto real tiene 158 archivos y 1,0 MB |
| Bases fijadas | Dockerfile:14-15, versión exacta **y** digest |
| Señal de terminación | `docker stop -t 30` → **1,4 s, exit 143**, `Graceful shutdown complete`, **una sola** línea `app.stopping` (corrige el duplicado visto en la etapa 21) |
| 9090 no sale | Dockerfile sin `EXPOSE 9090`; `curl 127.0.0.1:9090` desde el anfitrión → sin conexión; desde otro contenedor → `Connection refused` (escucha en 127.0.0.1) |
| Sonda correcta | `/actuator/health/readiness` y `/liveness` → `{"status":"UP"}`; la API devuelve 404 para `/actuator/health` |
| Memoria con 512 MB | 257 MiB en reposo, sin OOM ni reinicios |

## 7. Limitaciones asumidas (no son hallazgos)

| Limitación | Por qué no es un hallazgo |
| --- | --- |
| Los `*IT` no corren dentro del build | Necesitan Docker (Testcontainers); decisión documentada: corren antes, en el pipeline (etapa 24) |
| El perfil `prod` exige TLS en el puerto de la API y PostgreSQL `verify-full` | Decisión de seguridad de etapas anteriores; incompatible con una PaaS que termina TLS por fuera, ya señalado en docs/22 §0 |
| No se usó `jlink`, AppCDS ni imagen nativa | Decisión justificada en docs/22 §3 (riesgo de módulos omitidos frente a un ahorro de disco que no reduce memoria) |
| Prometheus de compose no raspa el contenedor | Para no romper `InstanciaCaida`; documentado en docs/22 §5 |
| Sin firma de imagen ni SBOM | Fuera del alcance pedido; el escaneo cubre la lista de dependencias |
| No se midió el primer arranque con migraciones sobre una base vacía | Se declara en H4 como dato faltante |

## 8. Orden sugerido de remediación

Criterio: **primero lo que expone una credencial o permite escalar, después lo que ya está publicado y es explotable, después lo que impide saber qué se publicó, y al final lo que sólo agrega megabytes.**

1. **H1** — una credencial anidada acaba en el registro; es barato y es el único hallazgo donde el archivo promete una protección que no da.
2. **H2** — 8 críticas en lo que ya se publicaría; es lo que más pesa en impacto real, pero cuesta más (subir versiones y volver a probar) y la herramienta que lo vigila no existe todavía.
3. **H5** y **H6** — sin versión identificable ni escáner programado no se puede operar el resto; la etapa 24 los necesita. **Si el pipeline de la etapa 24 fija un umbral de HIGH/CRITICAL, H2 lo dejaría en rojo desde el primer día: conviene remediar H2 antes de activar ese gate, o arrancarlo con un archivo de excepciones fechado.**
4. **H3** — cambia el comportamiento por omisión; requiere decisión del equipo (¿la imagen debe negarse a arrancar sin perfil?).
5. **H4** — ajuste de un número, pero hay que medir el primer arranque.
6. **H7** — reproducibilidad: valioso para verificar artefactos, sin urgencia de seguridad.
7. **H8, H9** — peso y superficie sin vulnerabilidades conocidas hoy.

## 9. Remediación (2026-11-09)

Los 9 hallazgos se atendieron en el orden de §8. Cada fila tiene el cambio, el comando que lo comprueba y el resultado **medido** después.

| # | Cambio | Comprobación | Antes → después (medido) |
| --- | --- | --- | --- |
| H1 | `.dockerignore` reescrito: todo patrón de secretos lleva `**/`; se añaden `*.truststore`, `*.cer`, `*.der`, `*.gpg`, `id_*`, `credentials*.json`, `service-account*.json`, `*.secret`, `.github/`. Test `DockerignoreTest` (4 tests) custodia la forma del archivo | Contexto de prueba con 41 señuelos (raíz y anidados) y 7 archivos legítimos | Antes entraron **13 de 13** señuelos anidados → ahora **0**; entran sólo los 7 legítimos (`.env.example`, `docs/api/openapi.yaml`, `mvnw`, `pom.xml`, `Foo.java`, `application*.properties`) |
| H2 | `pom.xml`: propiedades `tomcat.version` 10.1.61, `jackson-bom.version` 2.21.8, `netty.version` 4.1.140, `httpcore5.version` 5.4.4, `httpclient5.version` 5.6.5, `postgresql.version` 42.7.14, `rabbit-amqp-client.version` 5.37.1. Excepción fechada en `.trivyignore` para las dos de `spring-webmvc` | Suite completa con las versiones nuevas y Trivy 0.58.1 sobre la imagen reconstruida | Antes **22** HIGH/CRITICAL → ahora **2**. Suite: **371 unitarios + 67 de integración, 0 fallos**. Las 2 restantes (`spring-webmvc 6.2.19`, `CVE-2026-47884` y `CVE-2026-47890`) sólo tienen corrección en 7.0.9: 6.2.19 es la última 6.2 en Maven Central y Boot 3.5.16 la última 3.5.x. **Siguen siendo deuda**, registrada hasta 2026-12-31; no se evaluó si son alcanzables |
| H3 | `ENV SPRING_PROFILES_ACTIVE=prod` en la imagen; compose lo sobrescribe a propósito (`compose`) | `docker run --rm flight-reservations:local` sin nada | Antes arrancaba `healthy` con valores de desarrollo → ahora **`exit=1`**: `Could not load store from '${TLS_KEYSTORE}'`. Con compose sigue arrancando |
| H4 | `--start-period` 60 s → 180 s | Contenedor con `-m 512m --cpus 1` contra una base **vacía** (4 migraciones) | Antes `unhealthy` a los ~66 s con arranque de 90,6 s (equipo cargado) → ahora arranque de **31,7 s**, `healthy` a los 42 s, `FailingStreak=0`. El peor caso medido (90,6 s) cabe dos veces en 180 s |
| H5 | `VERSION` y `REVISION` sin valor por omisión y con comprobación; `ENV SERVICE_VERSION=${VERSION}`; compose pasa `local` y `local-build` | `docker build -t x .` sin argumentos; `docker image inspect --format '{{json .Config.Labels}}'` | Antes `revision=unknown` → ahora el build **falla en 2,2 s** sin los argumentos, y la imagen lleva `revision=remediacion-h1-h9` (SHA real cuando lo pase el pipeline) y `SERVICE_VERSION` en los logs |
| H6 | `FROM` literales (Dependabot no ve los `ARG`) y `.github/dependabot.yml` (docker y maven, semanal, agrupado). El escaneo programado **no** se hizo aquí: es de la etapa 24 | `cat .github/dependabot.yml`; no se puede ejecutar fuera de GitHub | Antes sin ningún mecanismo → ahora Dependabot **configurado pero no ejecutado todavía** (solo actúa en GitHub). Sigue faltando el escaneo programado de la imagen |
| H7 | `project.build.outputTimestamp` en el `pom.xml`; `.mvn/settings.xml` + `.mvn/maven.config` (`-gs`) con un espejo `id=central` que lleva todo a Maven Central | Dos `clean package` seguidos; resolución en frío con repositorio vacío; `./mvnw -o test-compile` en el anfitrión | Antes `b74bf14c…` ≠ `71b9e959…` → ahora el **mismo hash** (`2aad0896…`) en ambos. Resolución en frío: `BUILD SUCCESS`, sin avisos 401 y **621 de 621** artefactos desde `central`; los archivos que mencionan `maven.pkg.github.com` pasaron de 171 a 1 (no se verificó cuál; el pom que declara la URL es el candidato). Sin red, el anfitrión sigue compilando |
| H8 | Se quita `gnupg` y dependencias y las herramientas `jwebserver`, `jrunscript`, `rmiregistry`, `jfr` | `apk info \| wc -l`; `ls /opt/java/openjdk/bin` | 73 → **44** paquetes; el JRE queda con `java` y `keytool`; sistema de archivos visible 281 → **270 MiB**. **Los bytes que se descargan no bajan** (borrar en una capa nueva no reduce las anteriores) |
| H9 | Perfil de Maven `image` (`-Pimage` en el Dockerfile) que excluye `application-local.properties` del jar | `unzip -l /app/app.jar \| grep application-local` | Antes presente → ahora **ausente**. `swagger-ui-5.32.2.jar` **sigue** en la imagen: en `prod` sólo lo apaga una propiedad (`API_DOCS_ENABLED=false`); quitarlo exigiría otro artefacto de springdoc y se deja como residuo de severidad baja |

### Qué queda abierto

| Residuo | Por qué | Quién lo cierra |
| --- | --- | --- |
| 2 críticas de `spring-webmvc` 6.2.19 | No existe versión corregida en la rama; `.trivyignore` con caducidad 2026-12-31 | Revisar al salir 6.2.20 o al migrar a Spring Boot 4 |
| Escaneo programado de la imagen publicada | Es del pipeline | Etapa 24 |
| Dependabot sin ejecutar | Sólo corre en GitHub | Primer lunes tras subir el archivo |
| `swagger-ui` dentro de la imagen | Baja severidad, sin perfil de Maven que lo omita | Opcional |
| Tamaño descargable de la base (≈ 212 MB) | Cambiarlo exige otra base (descartada en docs/22 §3) | — |
| `prod` exige TLS en el puerto de la API | Decisión de seguridad previa; limita las PaaS que terminan TLS por fuera | Decisión del equipo |
