# ══════════════════════════════════════════════════════════════════════════════════════════════════════════════════
# Imagen de flight-reservations (etapas 22 y 23, docs/22-dockerfile.md y docs/23-auditoria-imagen.md). Dos etapas: compilar con
# JDK + Maven wrapper y ejecutar con un JRE. Nada de la etapa de compilación (JDK, Maven, ~/.m2, código fuente) llega a la
# imagen final.
#
# Construir (VERSION y REVISION son OBLIGATORIAS: sin ellas no hay forma de saber de qué commit salió una imagen):
#   docker build -t flight-reservations:$(git rev-parse --short HEAD) \
#                --build-arg VERSION=0.0.1-SNAPSHOT --build-arg REVISION=$(git rev-parse HEAD) .
# Ejecutar : ver compose.yaml (perfil `app`) y la tabla de variables de docs/22-dockerfile.md §4.
# Los tests NO corren aquí: los *IT necesitan Docker (Testcontainers) y anidarlo en un build es un problema que no hace
# falta tener. Corren antes, en el pipeline (`mvn verify -Pintegration`), y esta imagen se construye sólo si pasaron.
#
# Las bases se fijan con LITERALES (no con ARG) para que Dependabot/Renovate puedan proponer la actualización de la etiqueta y
# del digest (hallazgo H6): una herramienta que no ve el FROM no avisa de nada.
# ══════════════════════════════════════════════════════════════════════════════════════════════════════════════════

# ─── Etapa 1: compilación ──────────────────────────────────────────────────────────────────────────────────────────
# Temurin 21.0.13 + Alpine 3.24 por versión exacta Y digest: dos builds parten de la misma base aunque la etiqueta se mueva.
# Nunca `:latest` ni `21-jdk`. Se sube de versión cambiando etiqueta y digest juntos (`docker pull <etiqueta>` muestra el digest).
FROM eclipse-temurin:21.0.13_9-jdk-alpine-3.24@sha256:82801f9dcdcbad5a05082aba8c86d1da5b72ccb498e71318b1f91b5a477887b3 AS build
WORKDIR /build

# Capa A (cambia sólo si cambia el pom o el wrapper): el wrapper descarga Maven 3.9.9 (versión y SHA-256 fijados en
# .mvn/wrapper/maven-wrapper.properties) y `dependency:go-offline` baja todas las dependencias y plugins del proyecto. Un
# cambio en una clase Java no invalida esta capa, así que no vuelve a descargarse el repositorio Maven entero.
COPY mvnw ./
COPY .mvn .mvn
COPY pom.xml ./
# `sed` quita los CRLF por si el script se editó en Windows (un `#!/bin/sh\r` no arranca en Linux); `chmod` porque el bit de
# ejecución no sobrevive a todos los sistemas de archivos.
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -B -ntp dependency:go-offline

# Capa B (cambia con el código): sólo src/main y el contrato OpenAPI que el pom copia al classpath (docs/api/openapi.yaml).
# El resto de docs/ y src/test no entran (ver .dockerignore): tocar un documento o un test no invalida esta capa.
COPY src/main src/main
COPY docs/api/openapi.yaml docs/api/openapi.yaml
# -Pimage: el artefacto no lleva application-local.properties (perfil de desarrollo con documentación pública; H9).
# maven.test.skip: ni compila ni ejecuta tests. jacoco.skip: el agente de cobertura no tiene sentido sin tests.
# Sin `-o`: `go-offline` no deja en la capa A algunos artefactos de test-scope que el resolutor sí pide (medido: hamcrest-core y
# byte-buddy-agent fallaron en modo offline); Maven baja lo que falte y la capa A sigue evitando casi toda la descarga.
RUN ./mvnw -B -ntp -Pimage -Dmaven.test.skip=true -Djacoco.skip=true package \
 && mv target/flight-reservations-*.jar target/app.jar

# Jar por capas (herramienta `tools` de Spring Boot 3.3+, sustituye a `layertools`): separa dependencias (cambian poco),
# loader, SNAPSHOTs y clases de la aplicación (cambian en cada commit). En un redeploy el registro sube sólo la capa que cambió
# (unos KB de clases en lugar de ~80 MB de jar). Además el arranque no descomprime el fat-jar.
RUN java -Djarmode=tools -jar target/app.jar extract --layers --destination extracted

# ─── Etapa 2: ejecución ────────────────────────────────────────────────────────────────────────────────────────────
# JRE (sin javac, jlink ni jdeps) sobre Alpine: sin Maven, sin ~/.m2, sin código fuente.
FROM eclipse-temurin:21.0.13_9-jre-alpine-3.24@sha256:ac05c3c42b7c2f1a52c9bd52f01041fa1958231b15ebeae7420429cbc5baf474 AS runtime

# H5: identidad de la imagen. Sin valor por omisión y con comprobación: un build sin versión o sin commit FALLA en vez de producir
# una imagen que dice «unknown». Esta etapa no depende de la de compilación, así que BuildKit la ejecuta en paralelo y el error
# aparece en segundos, no después de compilar.
ARG VERSION
ARG REVISION
RUN test -n "${VERSION}" && test -n "${REVISION}" || { echo "ERROR: faltan --build-arg VERSION=... y REVISION=<sha del commit>" >&2; exit 1; }
LABEL org.opencontainers.image.title="flight-reservations" \
      org.opencontainers.image.version="${VERSION}" \
      org.opencontainers.image.revision="${REVISION}" \
      org.opencontainers.image.description="API de reservas de vuelos (Spring Boot 3.5, Java 21)"

# Usuario y grupo sin privilegios con UID/GID numéricos (>10000): Kubernetes (runAsNonRoot) sólo puede verificar un USER
# numérico. Sin shell de login, sin directorio personal real. Los archivos de la aplicación quedan de root y de sólo lectura
# para este usuario: un fallo de la aplicación no puede reescribir su propio código.
# H8: se quita de la base lo que una API sin interfaz no usa. `gnupg` y sus dependencias sólo sirven para verificar la descarga del
# JDK al construir la imagen base (73 → 44 paquetes) y las herramientas del JRE que son servidores o intérpretes sueltos.
# OJO: borrar en una capa NUEVA quita los archivos del sistema de archivos visible (menos superficie) pero NO reduce los bytes
# que se descargan; eso sólo lo daría otra base (descartada en docs/22 §3).
RUN addgroup -g 10001 -S app && adduser -u 10001 -S -G app -H -h /app -s /sbin/nologin app \
 && apk del --no-cache gnupg gnupg-dirmngr gnupg-keyboxd gnupg-utils gnupg-wks-client gnupg-gpgconf gpg gpg-agent gpg-wks-server gpgsm gpgv pinentry \
 && rm -f /opt/java/openjdk/bin/jwebserver /opt/java/openjdk/bin/jrunscript /opt/java/openjdk/bin/rmiregistry /opt/java/openjdk/bin/jfr

WORKDIR /app
# De la capa que menos cambia a la que más cambia: el orden es lo que hace útil el caché de capas.
COPY --from=build /build/extracted/dependencies/ ./
COPY --from=build /build/extracted/spring-boot-loader/ ./
COPY --from=build /build/extracted/snapshot-dependencies/ ./
COPY --from=build /build/extracted/application/ ./

# Sólo se publica la API. El puerto de gestión (MANAGEMENT_PORT, 9090 por omisión) NO se declara con EXPOSE a propósito:
# la decisión de docs/19 §7.1 es que Actuator no sale de la red interna.
EXPOSE 8080

# H3: la imagen NACE como producción. Sin este ENV, una imagen desplegada sin perfil arrancaba «bien» con los valores de
# desarrollo (contraseña de base por omisión, ENVIRONMENT=local, sin clave de actorRef, sin TLS) y nada se negaba. Con `prod`,
# ProductionSecurityGuard exige emisor OIDC, TLS (keystore montado), PostgreSQL verify-full, usuario de migraciones distinto,
# ENVIRONMENT, clave de actorRef y MANAGEMENT_ADDRESS: olvidar algo es un error de arranque, no un modo degradado. El desarrollo
# local lo sobrescribe a propósito (compose.yaml: SPRING_PROFILES_ACTIVE=compose). Limitación conocida: una PaaS que termina TLS
# por fuera no puede usar `prod` tal cual (docs/22 §0).
ENV SPRING_PROFILES_ACTIVE=prod
# H5: los logs y las métricas dicen de qué versión salieron sin que el despliegue tenga que acordarse de inyectarla.
ENV SERVICE_VERSION=${VERSION}

# Parámetros de JVM, sobrescribibles con JAVA_OPTS (no son secretos). Sólo se fija lo que el contenedor necesita:
#  · MaxRAMPercentage=75: por omisión Java usa el 25 % de la memoria del contenedor para el heap, que desperdicia tres
#    cuartos de una capa gratuita de 512 MB; el 25 % restante cubre metaspace, pilas de hilos, buffers directos y el
#    propio sistema. Más de 75 % expone al OOM-killer del kernel antes que a un OutOfMemoryError con traza.
#  · ExitOnOutOfMemoryError: tras un OOM la JVM queda en estado indefinido; es mejor que muera y el orquestador la reinicie.
# Lo que NO se fija: el recolector (Java 21 elige Serial en <2 CPU o <1792 MB y G1 en el resto, que es lo correcto para
# una capa gratuita y para un servidor grande) ni los hilos (no hay pool que dimensionar).
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError"

# Sin HEALTHCHECK propio no hay `depends_on: service_healthy` en compose ni estado "healthy" en `docker ps`. Usa la sonda de
# readiness del puerto de gestión, que escucha en 127.0.0.1 (valor por omisión de MANAGEMENT_ADDRESS) y por eso responde
# desde dentro del contenedor sin abrir nada hacia fuera. wget viene en BusyBox: no se instala nada. Kubernetes y las
# plataformas PaaS ignoran esta instrucción y usan su propia sonda contra /actuator/health/readiness (docs/22 §3).
# H4: start-period = 180 s. Medido con 1 CPU y 512 MB en un equipo cargado: arranque de 90,6 s con la base ya migrada (y más con las
# migraciones de una base vacía, docs/23 §9). Los fallos durante el periodo de gracia no cuentan, y en cuanto la sonda responde
# la imagen pasa a `healthy`: un valor holgado no retrasa nada, uno corto marcaba `unhealthy` una aplicación que sólo arrancaba.
HEALTHCHECK --interval=10s --timeout=3s --start-period=180s --retries=3 \
  CMD wget -q -T 2 -O /dev/null "http://127.0.0.1:${MANAGEMENT_PORT:-9090}/actuator/health/readiness" || exit 1

# Desde aquí nada corre como root.
USER 10001:10001

# `exec`: el shell se reemplaza por la JVM, que pasa a ser el PID 1 y recibe SIGTERM directamente. Con la forma de shell
# "java ..." (o sin exec) la señal llegaría a `sh`, que no la reenvía: el contenedor esperaría su plazo y moriría con SIGKILL,
# cortando peticiones en vuelo y anulando el apagado elegante (server.shutdown=graceful, 15 s). El shell sólo está para
# expandir JAVA_OPTS. Sin credenciales: toda la configuración entra por variables de entorno en el despliegue.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
