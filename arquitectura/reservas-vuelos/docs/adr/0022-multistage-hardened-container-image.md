# ADR 0022 — Imagen multietapa, sin privilegios, con bases fijadas por digest y sin tests dentro

- **Estado:** Aceptada
- **Fecha de la decisión:** 2026-11-09
- **Redactado:** 2026-11-09 (ADR escrito el mismo día de la decisión; la auditoría de 23 ya la había ajustado)
- **Etapa de origen:** 22 (implementación) y 23 (auditoría)
- **Documentos:** `docs/22-dockerfile.md` (decisiones y mediciones), `docs/23-auditoria-imagen.md` §9
- **Relacionados:** 0023 (el perfil con el que arranca la imagen), 0020 (puerto de gestión no expuesto), 0024 (quién la construye y publica), 0005 (los `*IT` no corren dentro del build)
- **Custodia:** `Dockerfile`, `.dockerignore`, `DockerignoreTest` (4 pruebas), `docker build` sin `VERSION` ni `REVISION` falla en 2,2 s (comprobado a mano)

## Contexto

La aplicación solo se ejecutaba con `./mvnw spring-boot:run`. Había que empaquetarla para correr en una capa gratuita de contenedores (≈ 512 MB), sin compilar con Docker anidado (los `*IT` necesitan Docker) y sin que una credencial, el historial de git o el JDK completo terminaran en una imagen que se publica en un registro. El apagado ordenado (15 s) exige que la JVM reciba SIGTERM.

## Decisión

Un `Dockerfile` de **dos etapas**: compilación con JDK 21 y el wrapper de Maven, y ejecución con un **JRE 21 Alpine** (`eclipse-temurin:21.0.13_9-…-alpine-3.24`), ambas bases fijadas por **versión exacta y digest**, con el `FROM` literal para que Dependabot lo vea. Las dependencias se resuelven en su propia capa y el jar se extrae **por capas** (`-Djarmode=tools extract --layers`). Se compila con `-Pimage -Dmaven.test.skip=true` (sin tests y sin `application-local.properties`). El proceso corre como **usuario 10001**; el `ENTRYPOINT` usa `exec` para que la JVM sea PID 1; `JAVA_OPTS` fija `-XX:MaxRAMPercentage=75` y `-XX:+ExitOnOutOfMemoryError`; un `HEALTHCHECK` consulta la sonda de readiness. `VERSION` y `REVISION` son **obligatorios** en el build. El `.dockerignore` excluye secretos con patrones `**/` y deja pasar solo `docs/api/openapi.yaml`. Compose lo ejecuta con el sistema de archivos en solo lectura, `cap_drop: [ALL]` y `no-new-privileges`.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| `gcr.io/distroless/java21` | No trae `wget`: el `HEALTHCHECK` sería imposible sin otra herramienta | Que la sonda la haga solo el orquestador |
| Runtime recortado con `jlink` | Ahorraría ≈ 100 MB de disco (**estimado, no medido**) pero no memoria, y exige mantener una lista de módulos que falla solo en rutas raras (TLS, JGSS) | Un límite de tamaño de imagen que el JRE completo no cumpla |
| Ubuntu `-jre` | ≈ 100 MB más (`docs/22` §3) | — |
| Ejecutar los `*IT` dentro del build | Obligaría a Docker anidado | — |
| Fijar solo la etiqueta, sin digest | La etiqueta se puede mover: dos builds partirían de bases distintas | — |

## Consecuencias

**Mejora**
- Medido: **270 MiB** de sistema de archivos (objetivo ≤ 300), apagado con SIGTERM en **1,4 s con código 143**, arranque a `healthy` en ≈ 21 s sin límites y en **31,7 s con 1 CPU y 512 MB** (base vacía).
- Un redeploy cambia solo la capa de clases (≈ 373 kB) frente a ≈ 82,7 MB de dependencias (medido con `docker history` en la imagen actual, tras subir las dependencias).
- Sin herramientas de compilación ni código fuente en la imagen (`which javac mvn git` y `find` vacíos); el contexto de build real es de 160 archivos y 1,0 MB (medido con un `COPY . /ctx` desechable).

**Empeora / deuda y riesgos aceptados**
- La base pesa ≈ 212 MB descargables: borrar paquetes en una capa nueva (`apk del gnupg`) reduce lo visible (73 → 44 paquetes) pero **no los bytes que se bajan**.
- El primer build en frío tarda **5 min 12 s** (dependencias de Maven); con la capa en caché, 14-34 s.
- El digest fijado congela también los parches: depende de Dependabot (configurado, **no ejecutado** todavía) y del escaneo semanal (0025).
- El jar es determinista (mismo hash en dos builds, `project.build.outputTimestamp`), pero el digest de la **imagen** puede cambiar por las marcas de tiempo de las capas.
- Dos vulnerabilidades críticas de `spring-webmvc` siguen registradas como deuda hasta 2026-12-31 (0025).

> **Corrección (etapa 27, 2026-11-09):** la cifra de dependencias era de antes de actualizarlas; se volvió a medir (H14).
