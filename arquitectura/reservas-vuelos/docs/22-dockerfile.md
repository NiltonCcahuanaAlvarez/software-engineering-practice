# 22 — Dockerfile multietapa y `.dockerignore`

Etapa: implementación. Fecha: 2026-11-09. Archivos: [`Dockerfile`](../Dockerfile), [`.dockerignore`](../.dockerignore), servicio `reservations` en [`compose.yaml`](../compose.yaml).
Estado: **construida y ejecutada** (Docker 29.9.2, Docker Desktop, Windows 11). Cada cifra de este documento está marcada como *medida* (salida de un comando de §6) o *estimada*.
**Actualizado tras la auditoría ([docs/23](23-auditoria-imagen.md) §9):** la imagen nace como `prod`, `VERSION` y `REVISION` son obligatorios, el periodo de gracia del `HEALTHCHECK` es de 180 s, se quitan `gnupg` y herramientas del JRE, el artefacto no lleva el perfil `local`, las dependencias con CVE se subieron y los `FROM` son literales. Donde una cifra cambió, aparece la nueva.

## 0. Diferencias entre el requerimiento y el repositorio real

| El requerimiento dice | El repositorio real | Efecto en la imagen |
| --- | --- | --- |
| `com.ejemplo.reservations`, `application.yml` | `com.example.reservations`, `application.properties` | Ninguno técnico; se documenta contra los nombres reales |
| `spring.config.import: optional:file:./.env[.properties]` | **No existe** tal import: la aplicación no lee ningún `.env` | El riesgo «el `.env` entra y se lee dentro del contenedor» no aplica; `.env` sigue excluido por defensa |
| `DB_USERNAME`, `JWT_*`, `PII_ENCRYPTION_KEY`, `REDIS_*`, `RABBIT_*`, `CATALOG_*` | `DB_USER`, `OIDC_ISSUER/AUDIENCE/JWK_SET_URI`, `BROKER_*`, `SPRING_DATA_REDIS_*`; **no hay clave de cifrado de PII** | La tabla de §4 usa las variables reales |
| Spring Boot 3.5.7 | 3.5.16 | — |
| Hilos virtuales encendidos | **No** están encendidos (`spring.threads.virtual.enabled` no existe) | No cambia nada en la imagen; el dimensionamiento sigue sin depender de un pool |
| Apagado elegante de 25 s | **15 s** (`server.shutdown=graceful`, `timeout-per-shutdown-phase=15s`) | `stop_grace_period: 25s` en compose (> 15 s) |
| Sondas `liveness`/`readiness` «habilitadas» en el yml | **No lo estaban**: Spring Boot sólo las publica solo dentro de Kubernetes | Se añadió `management.endpoint.health.probes.enabled=true` (y un test que lo custodia) |
| `docs/` se excluye entero | `pom.xml` copia `docs/api/openapi.yaml` al classpath (`/contracts/openapi.yaml`) | `.dockerignore` excluye `docs/*` **salvo** ese archivo |
| PostgreSQL 17 en compose | `postgres:18-alpine` | Sin efecto en la imagen |
| El perfil por omisión sirve para producción | El perfil `prod` exige **TLS en el puerto de la API** (keystore PKCS12) y PostgreSQL con `sslmode=verify-full` | Una PaaS que termina TLS por fuera no puede usar `prod` tal cual (§7) |

## 1. Qué construye el `Dockerfile`

```
Etapa build (JDK 21 Alpine)                       Etapa runtime (JRE 21 Alpine)
  ├ capa A: mvnw + .mvn + pom.xml                   ├ usuario app (10001:10001)
  │         └ dependency:go-offline (≈300 MB)       ├ /app  ← dependencies   (82,1 MB)  ← casi nunca cambia
  ├ capa B: src/main + docs/api/openapi.yaml        │       ← spring-boot-loader  (4 kB)
  │         └ mvnw package (sin tests)              │       ← snapshot-deps       (4 kB)
  └ extract --layers  ───────────────────────────►  │       ← application    (373 kB)  ← cambia en cada commit
                                                    └ ENTRYPOINT sh -c "exec java $JAVA_OPTS -jar /app/app.jar"
```

Nada de la etapa `build` (JDK, Maven, `~/.m2` de 318 MB, código fuente) llega a la imagen final: *medido* con `find` y `which` dentro del contenedor (§6.4).

## 2. `.dockerignore`: qué se excluye y por qué

Cada exclusión lleva su motivo en el propio archivo. Resumen: **seguridad** (`.env*` salvo `.env.example`, almacenes de claves y certificados, logs, volcados) y **peso/caché** (`target/` 137 MB, `.tools/` 259 MB, `.git/`, `.idea/`, `src/test/`, `docs/*` salvo el contrato, `ops/`, `scripts/`).
*Medido*: el contexto real de build son **158 archivos y 1,0 MB** (§6.1).

## 3. Tabla de decisiones

| Decisión | Se eligió | Alternativa descartada | Por qué |
| --- | --- | --- | --- |
| Imagen base de ejecución | `eclipse-temurin:21.0.13_9-jre-alpine-3.24` fijada por digest | `-jre` sin versión; `gcr.io/distroless/java21`; Ubuntu `-jre` | Versión exacta + digest: dos builds parten de la misma base. Distroless no trae `wget` (la sonda del `HEALTHCHECK` sería imposible sin otra herramienta); Ubuntu pesa ~100 MB más |
| JRE completo vs `jlink` | JRE de Temurin | `jlink` con los módulos que `jdeps` detecta | `jlink` ahorraría ~100 MB de disco *(estimado, no medido)* y no reduce la memoria en uso; añade una lista de módulos que se desactualiza en silencio y falla sólo en la ruta rara (TLS, JGSS). No compensa |
| Etapas | 2 (build, runtime) | 3 (deps, build, runtime) | Las capas A y B de la etapa `build` ya dan el caché de dependencias; una tercera etapa no añade nada |
| Dependencias en capa propia | `dependency:go-offline` tras copiar sólo `pom.xml` | `--mount=type=cache` | La capa es portable (`cache-from` en CI); el caché de `RUN --mount` vive sólo en ese builder |
| `package` sin `-o` | Online | Offline tras `go-offline` | **Medido**: offline falló (`hamcrest-core`, `byte-buddy-agent` de test-scope no se bajan en `go-offline`). La capa A sigue evitando casi toda la descarga |
| Jar por capas | `-Djarmode=tools extract --layers` | Fat-jar | Un redeploy sube ~373 kB (capa `application`) en lugar de ~82 MB; además el arranque no descomprime el jar |
| Usuario | `10001:10001`, sin shell, archivos de root de sólo lectura | `USER app` por nombre; root | El UID numérico permite `runAsNonRoot` en Kubernetes; la aplicación no puede reescribir su código |
| Flags de JVM | `MaxRAMPercentage=75`, `ExitOnOutOfMemoryError` | Fijar `-Xmx`; fijar el recolector; `HeapDumpOnOutOfMemoryError` | `-Xmx` fijo no escala con el límite del contenedor. El recolector lo elige Java 21 según CPU y memoria (**medido**: G1 con 8 CPU, Serial es lo esperable con 1). El volcado de heap podría contener datos de pasajeros |
| `ENTRYPOINT` | `sh -c "exec java $JAVA_OPTS …"` | Forma de shell sin `exec`; forma exec directa | Con `exec` la JVM es PID 1 (**medido**: `PID 1 app java …`) y recibe SIGTERM; la forma exec directa no permitiría sobrescribir `JAVA_OPTS` sin reconstruir |
| `HEALTHCHECK` en la imagen | Sí, `wget` a `127.0.0.1:${MANAGEMENT_PORT}/actuator/health/readiness` | Sólo la sonda del orquestador | Compose y `docker ps` la necesitan (`depends_on: service_healthy`); Kubernetes y las PaaS la ignoran y usan la suya |
| Puerto de gestión | No se hace `EXPOSE 9090`; `MANAGEMENT_ADDRESS` queda en el valor de la aplicación (127.0.0.1) | `ENV MANAGEMENT_ADDRESS=0.0.0.0` en la imagen | Si la imagen lo fijara, el chequeo de `ProductionSecurityGuard` («declarar MANAGEMENT_ADDRESS») pasaría siempre y dejaría de ser una decisión consciente |
| Perfil por omisión de la imagen | **`prod`** (`ENV SPRING_PROFILES_ACTIVE=prod`); compose lo sobrescribe con `compose` | Dejarlo en `default` (decisión original de la etapa 22) | La auditoría (H3) midió que sin perfil arrancaba `healthy` con valores de desarrollo y nada se negaba. Con `prod` olvidar algo es un error de arranque. Costo: una PaaS que termina TLS por fuera no puede usar `prod` tal cual (§0) |
| Identidad de la imagen | `VERSION` y `REVISION` obligatorios (el build falla sin ellos); `ENV SERVICE_VERSION=${VERSION}` | Valores por omisión `dev`/`unknown` | Una imagen que dice «unknown» no permite saber de qué commit salió (H5) |
| `HEALTHCHECK --start-period` | 180 s | 60 s (original) | Con 1 CPU y 512 MB el arranque medido llegó a 90,6 s y el contenedor figuró `unhealthy` (H4) |
| Bases en el `FROM` | Literales con etiqueta exacta y digest | `ARG JDK_IMAGE=…` | Dependabot no ve las imágenes definidas por `ARG` (H6) |

## 4. Variables de entorno que espera la imagen

Todas por entorno; **la imagen no contiene ningún valor sensible** (`docker history` y `docker inspect`, §6.5). **Desde la auditoría la imagen arranca con el perfil `prod`**: todas las marcadas «Sí en `prod`» son obligatorias *por omisión* (sin ellas el arranque falla; medido: `exit=1`, `Could not load store from '${TLS_KEYSTORE}'`). Con `SPRING_PROFILES_ACTIVE=compose` (o cualquier otro perfil sin archivo propio) rigen los valores de desarrollo de `application.properties`.

| Variable | Obligatoria | Qué pasa si falta |
| --- | --- | --- |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Sí (de hecho) | Usa `localhost:5433` / `reservations` / **`reservations_dev`**: en un contenedor no hay base ahí y el arranque falla en Flyway (**medido**: `exit=1` en 11,6 s) |
| `OIDC_ISSUER`, `OIDC_AUDIENCE`, `OIDC_JWK_SET_URI` | Sí para uso real | Sin emisor la API rechaza todos los tokens (401); en `prod` el arranque se niega |
| `MANAGEMENT_ADDRESS` | Sí en `prod`; en otros perfiles, sólo si Prometheus debe llegar | Escucha en `127.0.0.1` del contenedor: la sonda interna funciona, nadie más llega |
| `ENVIRONMENT` | Sí en `prod` | Los logs y las métricas dicen `local`; `prod` se niega a arrancar |
| `SERVICE_VERSION` | No: la imagen lo trae de `--build-arg VERSION` | Se puede sobrescribir en el despliegue |
| `RESERVATIONS_SECURITY_ACTOR_REF_KEY` | Sí en `prod` (≥ 32 caracteres) | Aviso en el log y `actorRef` distinto por instancia; `prod` se niega |
| `DB_MIGRATION_USER`, `DB_MIGRATION_PASSWORD` | Sí en `prod` | `prod`: no arranca (usuario de migración distinto del de ejecución) |
| `TLS_KEYSTORE`, `TLS_KEYSTORE_PASSWORD` | Sí en `prod` | `prod`: no arranca. El keystore se **monta**, no se hornea |
| `MESSAGING_ENABLED`, `MESSAGING_CONSUMER_ENABLED`, `BROKER_HOST/PORT/USER/PASSWORD/VHOST/SSL` | No | Mensajería apagada; el outbox sigue guardando eventos |
| `AIRPORT_CACHE_REDIS_ENABLED`, `SPRING_DATA_REDIS_HOST/PORT/PASSWORD/SSL_ENABLED` | No | Caché en memoria; sin Redis la aplicación degrada |
| `AIRPORT_PROVIDER_ENABLED`, `RESERVATIONS_AIRPORT_PROVIDER_BASE_URL`, `…_AUTH_VALUE` | No | Catálogo configurado por `AIRPORT_CODES` |
| `AIRPORT_CODES` | No | Lista vacía |
| `PORT`, `MANAGEMENT_PORT`, `DB_POOL_SIZE`, `DB_CONNECTION_TIMEOUT_MS`, `OUTBOX_DISPATCH_ENABLED`, `API_DOCS_ENABLED` (sólo `prod`) | No | Valores de `application.properties` |
| `JAVA_OPTS` | No | `-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError` |
| `SPRING_PROFILES_ACTIVE` | No | **`prod`** (la imagen lo fija; compose usa `compose`) |

## 5. Cambios en `compose.yaml`

Servicio `reservations` con perfiles `app` y `full`; `rabbitmq`, `redis` y `api-catalog` también pertenecen a `full`. Sin el perfil nada cambia para quien corre desde el IDE.

```bash
docker compose --profile app  up -d --build   # la aplicación + PostgreSQL
docker compose --profile full up -d --build   # además Redis, RabbitMQ y el catálogo de demostración
```

Compose sobrescribe el perfil (`SPRING_PROFILES_ACTIVE: compose`) y pasa `VERSION`/`REVISION` al build (`SERVICE_VERSION` y `GIT_SHA`, por omisión `local` y `local-build`).
Endurecimiento del contenedor: `read_only: true` + `tmpfs: /tmp`, `cap_drop: [ALL]`, `no-new-privileges`, puerto de la API sólo en `127.0.0.1`, **sin** publicar el 9090, `stop_grace_period: 25s`.
`full` sólo *añade* contenedores: que la aplicación los use lo deciden `MESSAGING_ENABLED`, `AIRPORT_CACHE_REDIS_ENABLED` y `AIRPORT_PROVIDER_ENABLED` (comentados en `.env.example`).
Prometheus de compose sigue raspando `host.docker.internal:9090` (la app del IDE); para raspar el contenedor haría falta otro objetivo y se dejó fuera para no romper `InstanciaCaida`.

## 6. Verificación (todo lo de abajo se ejecutó)

```bash
# 6.1 contexto de build: qué entra (Dockerfile desechable de dos líneas: FROM alpine:3.24 / COPY . /ctx)
docker build -q -f ctxprobe.Dockerfile -t ctx-probe . && docker run --rm ctx-probe sh -c 'find /ctx -type f | wc -l; du -sh /ctx'
# → 158 archivos, 1,0 MB

# 6.2 construir y medir
docker build -t flight-reservations:local --build-arg VERSION=0.0.1-SNAPSHOT --build-arg REVISION=$(git rev-parse HEAD) .   # sin los dos argumentos el build FALLA
docker history flight-reservations:local --format '{{.Size}}\t{{.CreatedBy}}'
docker run --rm --entrypoint sh flight-reservations:local -c 'du -sxm /'      # → 281 MiB de sistema de archivos

# 6.3 usuario
docker run --rm --entrypoint id flight-reservations:local                      # → uid=10001(app) gid=10001(app)

# 6.4 nada del build en la imagen
docker run --rm --entrypoint sh flight-reservations:local -c 'which javac mvn git curl; find / -xdev -name "*.java" -o -name pom.xml -o -name mvnw'   # → vacío

# 6.5 sin secretos
docker history flight-reservations:local --no-trunc | grep -iE 'password|secret|token|key'   # → una sola línea: `--keyserver` de la base (verificación GPG del JDK), no una credencial

# 6.6 arrancar contra el compose y probar la sonda (dentro del contenedor; el 9090 no se publica)
docker compose --profile app up -d --build
docker compose exec reservations wget -q -O- http://127.0.0.1:9090/actuator/health/readiness   # → {"status":"UP"}
docker inspect --format '{{.State.Health.Status}}' $(docker compose ps -q reservations)         # → healthy

# 6.7 apagado
docker stop -t 30 <contenedor>      # → 1,4 s, exit=143, log «Graceful shutdown complete»
```

Mediciones con la máquina de desarrollo cargada (estas cifras son de **este** equipo):

| Dato | Valor medido |
| --- | --- |
| Sistema de archivos de la imagen | **270 MiB** tras la auditoría (281 MiB antes de quitar `gnupg`; la suma de capas, que es lo que se descarga, no bajó); `docker images` informa 443 MB por la forma en que Docker Desktop cuenta, no se pudo conciliar |
| Por capa | base JRE ≈ 212 MB (Alpine 9 + paquetes 38 + JRE 165); dependencias 82,1 MB; clases de la app 373 kB |
| Build en frío (sin caché) | 4 min 54 s hasta llegar a `go-offline`; la capa A (dependencias) es el 90 % |
| Build con la capa A en caché | 34 s (29 s `package`) |
| Arranque hasta `healthy` | ≈ 21 s sin límites; **31,7 s con 1 CPU y 512 MB y una base vacía** (4 migraciones, equipo en calma); **90,6 s** con 1 CPU y 512 MB y el equipo cargado (peor caso medido) |
| Memoria en reposo | 308 MiB sin límite (G1); 257 MiB con límite de 512 MiB (sin OOM) |
| SIGTERM | 1,4 s, exit 143, una sola línea `app.stopping` |

El tamaño objetivo declarado es **≤ 300 MB de sistema de archivos** (cabe en el volumen de una capa gratuita y se descarga en segundos): se cumple con 270 MiB. No es un número que ahorre memoria: la memoria depende del heap, no de la imagen.

## 7. Limitaciones y decisiones fuera de alcance

- Los `*IT` no corren dentro del build (necesitan Docker): se ejecutan antes, en el pipeline (`mvn verify -Pintegration`), y la imagen se construye sólo si pasaron (etapa 24).
- El jar **sí** es reproducible desde la auditoría (`project.build.outputTimestamp`: dos builds, mismo hash); la *imagen* puede seguir cambiando de digest por las marcas de tiempo de las capas.
- `.mvn/settings.xml` + `.mvn/maven.config` redirigen todo repositorio a Maven Central (el espejo se llama `central` a propósito, para no invalidar los artefactos ya descargados).
- Dos CVE críticas de `spring-webmvc` 6.2.19 no tienen versión corregida en su rama: `.trivyignore` con caducidad (docs/23 §9).
- No se hizo `jlink`, ni AppCDS, ni imagen nativa (GraalVM): ver tabla de decisiones.
