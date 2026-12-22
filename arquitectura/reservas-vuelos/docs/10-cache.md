# 10 — Implementación de caché y lecturas condicionales

Proyecto Java 21 / Spring Boot 3.5.16, paquete real `com.example.reservations`, rutas `/api/v1/reservas`. No se cambian las firmas de los puertos ni se agregan endpoints administrativos, autenticación o operaciones hacia proveedores desconocidos.

La [ADR 0010](adr/0010-cache-public-data-only.md) contiene la tabla de trazabilidad completa, TTL justificados, estrategia de invalidación, estimación de memoria, interacción con locking optimista, puntos diferidos y límites de consistencia. El [README](../README.md) documenta activación, métricas y comandos.

## Funcionalidades implementadas

- Decorador cache-first de AirportCatalog, con cargas concurrentes del mismo código agrupadas por instancia.
- Almacenamiento tipado sólo para código/booleano. Memoria LRU con TTL positivo/negativo; Redis con capacidad compartida, scripts atómicos y expiración por entrada.
- Redis opcional; memoria por defecto. Los errores Redis producen miss y no interrumpen la operación de negocio. No se almacenan errores del proveedor como ausencias.
- Invalidación explícita interna de código; protección contra repoblación de cargas anteriores en la misma instancia. No hay escrituras de maestros ni webhooks todavía. Reservas/listas no generan claves cacheadas y sus escrituras no requieren invalidarlas.
- If-None-Match/304 en GET individual y listado. PostgreSQL sigue siendo el origen de estado/versión; no-store en todas las respuestas de reservas. OpenAPI 1.2.0 generado y versionado.
- Métricas Micrometer de hit/miss/error/tamaño/expulsión/invalidación, sin labels personales; ArchUnit mantiene la caché fuera del núcleo.
- Tests de TTL, capacidad, hit sin origen, invalidación, concurrencia, errores Redis, startup sin Redis, ausencia de datos sensibles, 304, lectura posterior a escritura, Redis real en Docker y regresión PostgreSQL/OpenAPI.

## Qué no se cachea

Disponibilidad/precios externos: aún no hay integración definida. Itinerarios compartidos: la carga actual de BookingCatalog participa en escrituras y no es la ruta de los GET; se requiere separar esa lectura y medirla antes de introducir datos obsoletos. Reservas y páginas: contienen pasajeros y generan alta cardinalidad/invalidation cost. Pagos, notificaciones e idempotencia: son operaciones con efectos laterales/garantías transaccionales, no datos descartables de una caché.

## Comandos de verificación

Resultado del 2 de noviembre de 2026: **BUILD SUCCESS**, 126 pruebas unitarias/de arquitectura y 21 de integración, cero fallos, errores u omisiones. PostgreSQL y Redis se ejecutaron localmente en Docker Desktop. El YAML actualizado pasó validación OpenAPI 3.0.3 y comparación completa con el documento del runtime. El proveedor de ciudades permanece desactivado por defecto; no se hicieron solicitudes a APIs externas reales.

Desde la carpeta de `pom.xml`:

```powershell
.\mvnw.cmd clean verify
.\scripts\docker-dev.ps1 Test
```

La primera orden no necesita PostgreSQL ni Redis. La segunda arranca PostgreSQL y Redis locales con Docker Desktop y ejecuta integración en esquemas/namespaces de prueba. Alternativamente, `mvnw -Pintegration verify` usa Testcontainers cuando no se proporcionan TEST_DATABASE_* / TEST_REDIS_PORT. Las simulaciones de APIs externas nunca contactan proveedores reales.

Los documentos de etapas 07/08 son snapshots históricos. Esta entrega y la ADR describen la configuración actual. Las pruebas del POST se adaptaron porque el nuevo requisito de hit sin origen reemplaza intencionalmente la política remote-first anterior.

## Inventario por paquete y contenido completo

Se incluyen abajo todos los archivos nuevos o modificados de esta etapa. La propia entrega `docs/10-cache.md` también es nueva.

### Configuracion, contratos y documentacion
- Nuevo: `docs/adr/0010-cache-public-data-only.md`
- Modificado: `pom.xml`
- Modificado: `compose.yaml`
- Modificado: `scripts/docker-dev.ps1`
- Modificado: `src/main/resources/application.properties`
- Modificado: `docs/api/openapi.yaml`
- Modificado: `README.md`

### Principal: com.example.reservations.infrastructure.adapter.in.rest
- Modificado: `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationController.java`
- Modificado: `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationEtags.java`

### Principal: com.example.reservations.infrastructure.adapter.out.airport
- Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/airport/CachingAirportCatalog.java`
- Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/airport/BoundedRemoteAirportCatalog.java`

### Principal: com.example.reservations.infrastructure.adapter.out.cache
- Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/cache/AirportExistenceCache.java`
- Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/cache/MemoryAirportExistenceCache.java`
- Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/cache/RedisAirportExistenceCache.java`
- Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/cache/ResilientAirportExistenceCache.java`

### Principal: com.example.reservations.infrastructure.config
- Nuevo: `src/main/java/com/example/reservations/infrastructure/config/AirportCacheProperties.java`
- Nuevo: `src/main/java/com/example/reservations/infrastructure/config/AirportCacheConfiguration.java`
- Nuevo: `src/main/java/com/example/reservations/infrastructure/config/AirportRedisConfiguration.java`
- Modificado: `src/main/java/com/example/reservations/infrastructure/config/ReservationConfiguration.java`
- Modificado: `src/main/java/com/example/reservations/infrastructure/config/OpenApiConfiguration.java`

### Pruebas: com.example.reservations
- Modificado: `src/test/java/com/example/reservations/ArchitectureTest.java`

### Pruebas: com.example.reservations.infrastructure.adapter.in.rest
- Modificado: `src/test/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationControllerTest.java`
- Modificado: `src/test/java/com/example/reservations/infrastructure/adapter/in/rest/ExternalCityValidationTest.java`

### Pruebas: com.example.reservations.infrastructure.adapter.out.airport
- Nuevo: `src/test/java/com/example/reservations/infrastructure/adapter/out/airport/CachingAirportCatalogTest.java`

### Pruebas: com.example.reservations.infrastructure.adapter.out.cache
- Nuevo: `src/test/java/com/example/reservations/infrastructure/adapter/out/cache/RedisAirportCacheIT.java`

### Pruebas: com.example.reservations.infrastructure.adapter.out.persistence
- Modificado: `src/test/java/com/example/reservations/infrastructure/adapter/out/persistence/PostgresPersistenceIT.java`

### Pruebas: com.example.reservations.infrastructure.config
- Nuevo: `src/test/java/com/example/reservations/infrastructure/config/AirportCacheConfigurationTest.java`
- Modificado: `src/test/java/com/example/reservations/infrastructure/config/ReservationConfigurationTest.java`

## Contenido completo

### Configuracion, contratos y documentacion

#### Nuevo: `docs/adr/0010-cache-public-data-only.md`

````markdown
# ADR 0010 — Caché de existencia de aeropuertos y lecturas condicionales

Fecha: 2026-11-02. Estado: implementado.

## Contexto y decisión

El repositorio real usa `com.example.reservations` y `/api/v1/reservas`. Mantiene los puertos `AirportCatalog`, `BookingCatalog`, `ReservationStore` y `ReservationQueryPort`; sus firmas no cambian. El proveedor externo de disponibilidad/precios aún no existe. La caché de la etapa 08 era local y remote-first: servía de respaldo, pero no evitaba llamadas exitosas repetidas.

Esta etapa solicita explícitamente que un hit no consulte al origen. Se adopta **cache-first** mediante `CachingAirportCatalog`, decorador del puerto AirportCatalog. Debajo queda `BoundedRemoteAirportCatalog`, que mantiene el límite de llamadas simultáneas. El cliente HTTP conserva sus decisiones: sin timeouts configurados, reintentos ni redirecciones. Las clases remote-first anteriores quedan como referencia compatible, pero no se cablean en producción. Los tests del POST se actualizan para esperar cero consultas remotas en un hit.

Sólo se cachean códigos públicos (máximo 10 caracteres) y booleanos. El almacenamiento tiene una interfaz específica; no admite objetos de dominio, DTOs, nombres, fechas de nacimiento, IDs de usuarios/reservas, itinerarios personales, pagos, tokens ni claves de idempotencia. Las reglas ArchUnit prohíben dependencias de los almacenes hacia modelos de dominio o DTOs REST.

## Trazabilidad y alcance

| Prioridad del análisis | Cuello de botella | Qué se cachea / clave | TTL | Invalidación | Archivos principales |
| --- | --- | --- | --- | --- | --- |
| 1 | API externa de disponibilidad/precios | Diferido: no hay proveedor, puerto ni formato definido | Sin decidir | Revalidación de precio/disponibilidad antes de confirmar, cuando exista | Ninguno; no se inventa la integración |
| 2 | Consultas de ciudades/aeropuertos de POST/PUT | Código → booleano. Namespace `{airports-v1}`, campos por código | Positivo 5 min; negativo 30 s | TTL; invalidate(code) interno; namespace nuevo ante cambio de catálogo | CachingAirportCatalog, AirportExistenceCache, MemoryAirportExistenceCache, RedisAirportExistenceCache, configuraciones AirportCache/Redis |
| 3 | GET individual y maestros de itinerarios | No se cachea el recurso ni maestros en esta etapa; ETag del DTO leído fresco | Ninguno | Cada lectura consulta PostgreSQL | ReservationController, ReservationEtags |
| 4 | GET listado | No se cachean páginas; ETag del resultado fresco | Ninguno | Cada página consulta PostgreSQL y se recalcula | ReservationController, ReservationEtags |
| 5 | POST/PUT/DELETE | No se cachean comandos, respuestas, versión ni idempotencia | Ninguno | No hay entradas de reservas que invalidar | Sin cambios de firmas ni de persistencia |
| 6 | Pagos/notificaciones | No se cachean operaciones con efectos laterales ni outbox | Ninguno | Persistencia transaccional existente | Sin cambios |

Se atiende primero el mayor ahorro implementable: catálogo externo compartido. Disponibilidad/precios permanece pendiente por ausencia de integración, no por preferir un punto menos costoso. Para revisar ese punto se necesitan el contrato real, parámetros que afectan precio, cuotas y tolerancia a obsolescencia.

Los itinerarios compartidos siguen pendientes: hoy `BookingCatalog.findItinerario` se usa para validar escrituras, mientras los GET materializan el grafo JPA a través de ReservationStore/ReservationQueryPort. Decorar BookingCatalog no ahorraría consultas de GET y haría obsoletos datos usados al escribir. Para revisarlo hace falta separar la carga de maestros para lectura, medir su coste/reutilización y definir sus operaciones de actualización e invalidación. No se cachea el grafo completo porque contiene pasajeros. Las páginas añaden alta cardinalidad por usuario/filtros/cursor, baja reutilización y un coste alto de invalidación en memoria limitada.

## TTL y memoria

- 5 minutos positivos conserva el límite de frescura aceptado en la etapa anterior para un catálogo relativamente estable; debe validarse con el proveedor real. No es apropiado automáticamente para inventario o tarifas.
- 30 segundos negativos limita cuánto tarda en reconocerse una ciudad recién incorporada. Un error HTTP/red jamás se convierte en un false cacheado.
- Al vencer, un 200 sin resultados vuelve a producir false y sustituye la entrada positiva vencida. Mientras un positivo está vigente no se consulta la API: es el cambio intencional respecto de remote-first.
- Capacidad por defecto: 1000 códigos. Configurable hasta 10000; no se precargan entidades de la base. El TTL positivo no puede superar una hora y el negativo no puede superar al positivo.
- Presupuesto orientativo de diseño: 256–512 bytes por código contando los dos índices y overhead de Redis, aproximadamente 0.25–0.5 MiB para 1000 entradas, además de la memoria base del servidor. **No es una medición ni una garantía para un free tier concreto.** Medir MEMORY USAGE y memoria total en el proveedor elegido y reducir capacidad si corresponde.
- Memoria local: LRU, expiración al acceder y purga al escribir/medir tamaño; los hits no recorren toda la caché.
- Redis: dos estructuras por namespace, hash de valores `0`/`1` y sorted set de vencimientos. Un script atómico usa TIME del servidor, purga vencidos y expulsa las entradas que vencen antes al superar capacidad. El límite es compartido entre instancias, no multiplicado por servidor de aplicación.
- Las dos claves usan el mismo hash tag. Tienen expiración por inactividad; el TTL lógico por entrada no se renueva al leer. Si Redis expulsa un índice y deja el otro, se descarta el conjunto inconsistente y se consulta al origen. No se sirve un valor sin vencimiento asociado.
- No se ejecuta CONFIG SET en Redis administrado. Si el proveedor admite allkeys-lru/LFU, puede usarlo como límite adicional del servidor. La capacidad de la aplicación sigue vigente aunque no tenga permiso para cambiar políticas. Si Redis rechaza escrituras por falta de memoria, se contabiliza el error y la reserva no falla por la caché.

Referencia sobre límites y expulsión: [Redis key eviction](https://redis.io/docs/latest/develop/reference/eviction/). Los TTL son decisiones de esta aplicación y no promesas del proveedor.

## Invalidación y consistencia

| Operación | Acción |
| --- | --- |
| POST de reserva | No invalida catálogo: no crea ni modifica aeropuertos. La unicidad sigue en PostgreSQL |
| PUT de reserva | No invalida catálogo: cambiar de itinerario no modifica maestros. El nuevo código se carga si falta |
| DELETE de reserva | No usa ni invalida catálogo; cancelación y versión quedan en PostgreSQL |
| Cualquier cambio de reserva | No hay listas ni reservas cacheadas. GET/listado vuelven al origen; no existe invalidación masiva de páginas |
| Cambio del catálogo externo sin aviso | TTL: no se dispone de webhook, versión ni puerto de escritura de maestros |
| Invalidación interna explícita de código | invalidate(code) elimina la entrada. En memoria impide repoblación por cargas anteriores de esa instancia |
| Cambio de proveedor o alcance de credenciales | Cambiar namespace de configuración en todas las instancias; el anterior vence por inactividad |

La invalidación interna es una primitiva comprobada por tests, no un endpoint administrativo expuesto sin seguridad. No se promete consistencia distribuida fuerte frente a futuras escrituras del catálogo: una carga iniciada en otra instancia podría repoblar después de invalidate. Antes de introducir CRUD/webhooks de maestros debe añadirse un token de generación distribuido o versionado del proveedor. Hoy no existen esas escrituras en el sistema; la única obsolescencia aceptada es la del TTL del catálogo público.

Las modificaciones de reservas **siempre leen versión/estado y referencias desde PostgreSQL**, conservan `If-Match` y `@Version`; no consultan una reserva cacheada. La caché de aeropuertos sólo responde existencia y no participa en el cálculo de versión o ETag. Una escritura concurrente legítima aún puede producir 409, pero una caché de reservas no introduce conflictos evitables.

## Disponibilidad y concurrencia

Redis está desactivado por defecto; el backend por defecto es memoria local y la aplicación no crea una conexión Redis automática. Cuando Redis está habilitado, errores de lectura se convierten en miss y errores de escritura no llegan al consumidor: se consulta el origen. No se usa una segunda copia local silenciosa de datos Redis que pueda sobrevivir a una invalidación compartida. Ésta es la distinción entre el fallback de despliegue a memoria (Redis desactivado) y el fail-open en tiempo de ejecución (Redis falla → origen).

> **Enmienda (etapa 29, 2026-11-09):** desde la etapa 18 esto ya no es del todo cierto. Un fallo suelto de Redis sigue siendo un *miss* (se consulta el origen), pero con el circuito de Redis abierto, o al agotar el tope de espera por petición, se usa una **copia local por instancia con TTL de hasta 1 min** (`CircuitBreakingAirportExistenceCache`, [ADR 0016](adr/0016-resilience-per-dependency-circuit-breaker-retry-fallback.md)). El texto anterior se conserva arriba porque describe la decisión de la etapa 10.

Redis tiene presupuesto de conexión/comando de 250 ms por defecto, configurable con propiedades Spring Data. Es independiente del cliente HTTP del catálogo, cuyos timeouts y reintentos no se modifican. No se reintentan operaciones de negocio. Redis no se incluye en la salud global de disponibilidad; los errores de caché se observan mediante métricas.

Las cargas del mismo código se agrupan dentro de cada instancia con un future compartido. No hay lock distribuido: varias instancias pueden cargar un miss simultáneamente. Se mantiene el límite de concurrencia remoto. Sin timeout del catálogo, un origen colgado también puede retener la carga compartida y sus consumidores; no se afirma disponibilidad total bajo esa restricción.

## HTTP y datos sensibles

GET individual y listado aceptan If-None-Match, comparación débil/lista de tags/comodín, y devuelven 304 sin cuerpo si el resultado fresco coincide. El recurso inexistente continúa devolviendo 404. Una actualización cambia el ETag y la siguiente lectura con el tag antiguo devuelve 200 con los datos actuales.

**Todos los endpoints de reservas, errores y respuestas 304 usan Cache-Control: no-store.** No se utiliza public, max-age ni private para autorizar almacenamiento de pasajeros. El ETag es un hash opaco, no datos personales en claro. No se almacenan cuerpos o tags en una caché interna. El 304 reduce payload cuando un cliente envía un validador, pero no ahorra consultas SQL y no autoriza al browser/proxy a retener el cuerpo. La prohibición de almacenamiento prima sobre el beneficio habitual de una caché HTTP.

El contrato OpenAPI generado se actualiza a 1.2.0 con los nuevos headers y 304 sin contenido; conserva paths, DTOs y semántica de escrituras.

## Observabilidad

Actuator expone `reservations.cache.hits`, `misses`, `errors`, `size`, `evictions` e `invalidations` mediante `/actuator/metrics/{nombre}`. Los únicos tags son `cache=airport_existence` y `backend=memory|redis`: no hay códigos, usuarios, pasajeros, URLs o secretos en labels.

Hits/misses cuentan accesos al almacén, incluyendo la comprobación adicional antes de cargar; no equivalen exactamente a peticiones HTTP. Size local es actual; size Redis es el último tamaño global observado en un script y puede quedar desactualizado sin tráfico. Las métricas nunca hacen I/O contra Redis. Evictions incluye vencimientos/expulsiones observados por esta instancia, pero no expulsiones del servidor ni expiración física de todo el namespace entre accesos; para esos eventos consultar métricas del proveedor. Invalidations cuenta invalidaciones ejecutadas sin error, aunque la clave ya no existiera.
````

#### Modificado: `pom.xml`

````xml
<?xml version="1.0" encoding="UTF-8"?>

<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">

    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>3.5.16</version>
        <relativePath/>
    </parent>

    <groupId>com.example</groupId>
    <artifactId>flight-reservations</artifactId>
    <version>0.0.1-SNAPSHOT</version>

    <name>Flight Reservations</name>
    <description>Esqueleto hexagonal de reservas de vuelos</description>

    <properties>
        <java.version>21</java.version>
    </properties>

    <dependencies>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-data-redis</artifactId>
        </dependency>
        <dependency>
            <groupId>org.apache.httpcomponents.client5</groupId>
            <artifactId>httpclient5</artifactId>
        </dependency>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-validation</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springdoc</groupId>
            <artifactId>springdoc-openapi-starter-webmvc-ui</artifactId>
            <version>2.8.17</version>
        </dependency>

        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-data-jpa</artifactId>
        </dependency>
        <dependency>
            <groupId>org.postgresql</groupId>
            <artifactId>postgresql</artifactId>
            <scope>runtime</scope>
        </dependency>
        <dependency>
            <groupId>org.flywaydb</groupId>
            <artifactId>flyway-core</artifactId>
        </dependency>
        <dependency>
            <groupId>org.flywaydb</groupId>
            <artifactId>flyway-database-postgresql</artifactId>
        </dependency>
        <dependency>
            <groupId>org.testcontainers</groupId>
            <artifactId>postgresql</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>com.tngtech.archunit</groupId>
            <artifactId>archunit-junit5</artifactId>
            <version>1.4.1</version>
            <scope>test</scope>
        </dependency>

        <!-- Base de Spring Boot -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter</artifactId>
        </dependency>

        <!-- API REST + Tomcat embebido -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>

        <!-- Spring Boot Actuator -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-actuator</artifactId>
        </dependency>

        <!-- Testing -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-test</artifactId>
            <scope>test</scope>
        </dependency>

    </dependencies>

    <build>
        <resources>
            <resource><directory>src/main/resources</directory></resource>
            <resource>
                <directory>docs/api</directory>
                <targetPath>contracts</targetPath>
                <includes><include>openapi.yaml</include></includes>
            </resource>
        </resources>
        <plugins>

            <!-- Plugin de Spring Boot -->
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
            </plugin>

            <!-- Cobertura de pruebas -->
            <plugin>
                <groupId>org.jacoco</groupId>
                <artifactId>jacoco-maven-plugin</artifactId>
                <version>0.8.13</version>

                <executions>

                    <execution>
                        <goals>
                            <goal>prepare-agent</goal>
                        </goals>
                    </execution>

                    <execution>
                        <id>report</id>
                        <phase>verify</phase>
                        <goals>
                            <goal>report</goal>
                        </goals>
                    </execution>

                </executions>
            </plugin>

        </plugins>
    </build>

    <profiles>
        <profile>
            <id>integration</id>
            <build>
                <plugins>
                    <plugin>
                        <groupId>org.apache.maven.plugins</groupId>
                        <artifactId>maven-failsafe-plugin</artifactId>
                        <executions>
                            <execution>
                                <goals><goal>integration-test</goal><goal>verify</goal></goals>
                            </execution>
                        </executions>
                    </plugin>
                </plugins>
            </build>
        </profile>
    </profiles>

</project>
````

#### Modificado: `compose.yaml`

````yaml
# Docker Desktop en Windows 11: usar Linux containers (backend WSL 2).
# PostgreSQL se ejecuta en Docker; no requiere el servicio PostgreSQL de Windows.
services:
  redis:
    image: redis:7.4-alpine
    profiles: [cache]
    command: [redis-server, --maxmemory, 8mb, --maxmemory-policy, allkeys-lru, --save, "", --appendonly, "no"]
    ports:
      - "127.0.0.1:${CACHE_REDIS_PORT:-6380}:6379"
    healthcheck:
      test: [CMD, redis-cli, ping]
      interval: 3s
      timeout: 2s
      retries: 10
  postgres:
    image: postgres:18-alpine
    environment:
      POSTGRES_DB: ${DB_NAME:-reservations}
      POSTGRES_USER: ${DB_USER:-reservations}
      POSTGRES_PASSWORD: ${DB_PASSWORD:-reservations_dev}
      TZ: UTC
    ports:
      - "127.0.0.1:${DB_PORT:-5433}:5432"
    volumes:
      - postgres_data:/var/lib/postgresql
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U $$POSTGRES_USER -d $$POSTGRES_DB"]
      interval: 5s
      timeout: 5s
      retries: 12
    restart: unless-stopped
volumes:
  postgres_data:
````

#### Modificado: `scripts/docker-dev.ps1`

````powershell
[CmdletBinding()]
param(
    [ValidateSet('Up', 'Run', 'Test', 'Status', 'Down')]
    [string]$Action = 'Up',
    [string]$MavenRepository
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$dockerCommand = Get-Command docker.exe -ErrorAction SilentlyContinue
$dockerPath = if ($dockerCommand) { $dockerCommand.Source } else { $null }
if (-not $dockerPath) {
    $candidates = @(
        (Join-Path $env:LOCALAPPDATA 'Programs\DockerDesktop\resources\bin\docker.exe'),
        (Join-Path $env:ProgramFiles 'Docker\Docker\resources\bin\docker.exe')
    )
    $dockerPath = $candidates | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
}
if (-not $dockerPath) {
    throw 'No se encontro Docker Desktop. Instalarlo y abrir una nueva terminal.'
}

function Invoke-ProjectDocker {
    param([string[]]$Arguments)
    & $dockerPath --context desktop-linux @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw 'Docker no pudo completar la operacion. Comprueba que Docker Desktop este iniciado en modo Linux containers.'
    }
}

# Cambios de entorno limitados a este proceso; no cambia PATH ni variables del sistema.
$savedEnvironment = @{}
foreach ($name in @('PATH', 'DB_URL', 'DB_USER', 'DB_PASSWORD', 'AIRPORT_CODES',
        'TEST_DATABASE_URL', 'TEST_DATABASE_USER', 'TEST_DATABASE_PASSWORD', 'TEST_REDIS_PORT')) {
    $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}
Push-Location $projectRoot
try {
    # Tambien permite localizar docker-credential-desktop al descargar imagenes.
    $env:PATH = (Split-Path $dockerPath -Parent) + ';' + $env:PATH
    $engine = Invoke-ProjectDocker -Arguments @('info', '--format', '{{.OSType}}')
    if ($engine.Trim() -ne 'linux') { throw 'Este proyecto requiere Linux containers en Docker Desktop.' }

    if ($Action -eq 'Down') {
        Invoke-ProjectDocker -Arguments @('compose', 'down')
        Write-Host 'Contenedores detenidos. El volumen y sus datos se conservan.'
        return
    }
    if ($Action -eq 'Status') {
        Invoke-ProjectDocker -Arguments @('compose', 'ps')
        return
    }

    Invoke-ProjectDocker -Arguments @('compose', 'config', '--quiet')
    Invoke-ProjectDocker -Arguments @('compose', 'up', '-d', '--wait', '--wait-timeout', '120', 'postgres')
    if ($Action -eq 'Up') {
        Invoke-ProjectDocker -Arguments @('compose', 'ps')
        return
    }

    # Compose interpreta .env. La aplicacion y las pruebas reciben exactamente
    # los mismos valores; no se imprimen las credenciales ni el JSON resuelto.
    $configJson = Invoke-ProjectDocker -Arguments @('compose', 'config', '--format', 'json')
    $database = ($configJson -join "`n" | ConvertFrom-Json).services.postgres
    $port = $database.ports[0].published
    $databaseName = $database.environment.POSTGRES_DB
    $env:DB_URL = 'jdbc:postgresql://127.0.0.1:' + $port + '/' + $databaseName
    $env:DB_USER = $database.environment.POSTGRES_USER
    $env:DB_PASSWORD = $database.environment.POSTGRES_PASSWORD
    if (-not $env:AIRPORT_CODES) { $env:AIRPORT_CODES = 'LIM,CUZ,AQP' }

    $mavenArguments = @('-B')
    if ($MavenRepository) {
        $repositoryPath = if ([IO.Path]::IsPathRooted($MavenRepository)) {
            $MavenRepository
        } else {
            Join-Path $projectRoot $MavenRepository
        }
        $mavenArguments += '-Dmaven.repo.local=' + [IO.Path]::GetFullPath($repositoryPath)
    }
    if ($Action -eq 'Test') {
        Invoke-ProjectDocker -Arguments @('compose', '--profile', 'cache', 'up', '-d', '--wait', '--wait-timeout', '120', 'redis')
        $cacheJson = Invoke-ProjectDocker -Arguments @('compose', '--profile', 'cache', 'config', '--format', 'json')
        $env:TEST_REDIS_PORT = (($cacheJson -join "`n" | ConvertFrom-Json).services.redis.ports[0].published).ToString()
        $env:TEST_DATABASE_URL = $env:DB_URL
        $env:TEST_DATABASE_USER = $env:DB_USER
        $env:TEST_DATABASE_PASSWORD = $env:DB_PASSWORD
        $mavenArguments += @('-Pintegration', 'verify')
    } else {
        $mavenArguments += 'spring-boot:run'
    }
    & (Join-Path $projectRoot 'mvnw.cmd') @mavenArguments
    if ($LASTEXITCODE -ne 0) { throw 'Maven termino con errores; revisar la salida anterior.' }
} finally {
    foreach ($name in $savedEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], 'Process')
    }
    Pop-Location
}
````

#### Modificado: `src/main/resources/application.properties`

````properties
spring.application.name=flight-reservations
spring.main.web-application-type=servlet
server.port=${PORT:8080}
spring.jackson.deserialization.fail-on-unknown-properties=true
spring.jackson.mapper.allow-coercion-of-scalars=false
server.error.include-message=never
server.error.include-stacktrace=never
springdoc.api-docs.version=OPENAPI_3_0
springdoc.paths-to-match=/api/v1/reservas/**,/api/v1/reservas
springdoc.swagger-ui.path=/swagger-ui.html
springdoc.override-with-generic-response=false
springdoc.writer-with-order-by-keys=true
spring.datasource.url=${DB_URL:jdbc:postgresql://localhost:5433/reservations}
spring.datasource.username=${DB_USER:reservations}
spring.datasource.password=${DB_PASSWORD:reservations_dev}
spring.datasource.hikari.maximum-pool-size=10
spring.datasource.hikari.connection-timeout=10000
spring.jpa.hibernate.ddl-auto=validate
spring.jpa.open-in-view=false
spring.jpa.properties.hibernate.jdbc.time_zone=UTC
spring.jpa.properties.hibernate.type.java_time_use_direct_jdbc=true
spring.jpa.properties.hibernate.default_batch_fetch_size=32
spring.jpa.properties.hibernate.jdbc.batch_size=32
spring.jpa.properties.hibernate.query.fail_on_pagination_over_collection_fetch=true
spring.flyway.enabled=true
spring.flyway.locations=classpath:db/migration
# Configurar explícitamente en desarrollo. En producción reemplazar AirportCatalog.
reservations.airports=${AIRPORT_CODES:}
# Proveedor externo opcional. URL y credencial sólo se requieren al habilitarlo.
reservations.airport-provider.enabled=${AIRPORT_PROVIDER_ENABLED:false}
management.endpoints.web.exposure.include=health,info,metrics
# Redis es opt-in y no condiciona la salud global; no crear conexiones automáticas por estar en el classpath.
spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration,org.springframework.boot.autoconfigure.data.redis.RedisReactiveAutoConfiguration,org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration
management.health.redis.enabled=false
reservations.airport-cache.redis-enabled=${AIRPORT_CACHE_REDIS_ENABLED:false}
````

#### Modificado: `docs/api/openapi.yaml`

````yaml
openapi: 3.0.3
info:
  description: API sin seguridad en esta etapa. DTOs independientes del dominio. Fechas
    UTC; importes decimales como cadenas. ETag/If-Match para concurrencia. Las notificaciones
    se registran para entrega asíncrona.
  title: API de reservas de vuelos
  version: 1.2.0
servers:
- url: /api/v1
tags:
- description: "Creación, consulta, modificación y cancelación de reservas"
  name: Reservas
paths:
  /reservas:
    get:
      description: "Filtros AND; incluye canceladas si no se filtra estado. Orden\
        \ estable de alta ascendente. Cursores ligados a filtros y límite, sin instantá\
        nea entre páginas. Cursor inválido/incompatible: 400. Sin coincidencias: 200\
        \ con items vacío."
      operationId: listarReservas
      parameters:
      - in: query
        name: usuarioId
        required: false
        schema:
          type: string
          maxLength: 128
          minLength: 1
          pattern: "^[A-Za-z0-9_-]+$"
      - in: query
        name: estado
        required: false
        schema:
          $ref: "#/components/schemas/EstadoReserva"
      - in: query
        name: limite
        required: false
        schema:
          type: integer
          format: int32
          default: 20
          maximum: 100
          minimum: 1
      - in: query
        name: cursor
        required: false
        schema:
          type: string
          maxLength: 2048
          minLength: 1
      - in: header
        name: If-None-Match
        required: false
        schema:
          type: string
          maxLength: 4096
          minLength: 0
      responses:
        "200":
          content:
            application/json:
              schema:
                $ref: "#/components/schemas/PaginaReservasResponse"
          description: Página de reservas
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
        "304":
          description: Página sin cambios; sin cuerpo y no-store
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            ETag:
              schema:
                type: string
              style: simple
        "400":
          $ref: "#/components/responses/SolicitudInvalida"
        default:
          $ref: "#/components/responses/ErrorServicio"
      summary: Listar reservas con cursor
      tags:
      - Reservas
    post:
      description: "Referencias existentes. Idempotency-Key es global: reutilizar\
        \ una clave confirmada devuelve 409, incluso con el mismo cuerpo. No se crean\
        \ maestros. Valida aeropuertos y fechas futuras. Notificación asíncrona."
      operationId: crearReserva
      parameters:
      - description: "Clave única de la operación, generada por el cliente."
        in: header
        name: Idempotency-Key
        required: true
        schema:
          type: string
          maxLength: 100
          minLength: 0
          pattern: "^[A-Za-z0-9._:-]+$"
      requestBody:
        content:
          application/json:
            schema:
              $ref: "#/components/schemas/CrearReservaRequest"
        required: true
      responses:
        "201":
          content:
            application/json:
              schema:
                $ref: "#/components/schemas/ReservaResponse"
          description: Reserva creada
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            ETag:
              description: Copiar a If-Match para modificar
              schema:
                type: string
              style: simple
            Location:
              description: URI de la reserva
              schema:
                type: string
              style: simple
        "400":
          $ref: "#/components/responses/SolicitudInvalida"
        "404":
          $ref: "#/components/responses/NoEncontrado"
        "409":
          $ref: "#/components/responses/Conflicto"
        default:
          $ref: "#/components/responses/ErrorServicio"
      summary: Crear una reserva
      tags:
      - Reservas
  /reservas/{reservaId}:
    delete:
      description: "Cancelación lógica, sin cuerpo. Exige If-Match fuerte vigente;\
        \ ausencia/formato inválido: 400; desactualizado: 409. Repetir con ETag vigente\
        \ devuelve 200 sin nuevo evento. Conserva el recurso para GET."
      operationId: cancelarReserva
      parameters:
      - in: path
        name: reservaId
        required: true
        schema:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^[A-Za-z0-9_-]+$"
      - in: header
        name: If-Match
        required: true
        schema:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^\"[0-9]+-[a-f0-9]{64}\"$"
      responses:
        "200":
          content:
            application/json:
              schema:
                $ref: "#/components/schemas/ReservaResponse"
          description: Reserva cancelada
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            ETag:
              schema:
                type: string
              style: simple
        "400":
          $ref: "#/components/responses/SolicitudInvalida"
        "404":
          $ref: "#/components/responses/NoEncontrado"
        "409":
          $ref: "#/components/responses/Conflicto"
        default:
          $ref: "#/components/responses/ErrorServicio"
      summary: Cancelar una reserva
      tags:
      - Reservas
    get:
      description: "Incluye canceladas. Siempre lee el origen. If-None-Match coincidente\
        \ devuelve 304 sin cuerpo. Cache-Control: no-store; el ETag no autoriza almacenar\
        \ datos sensibles."
      operationId: obtenerReserva
      parameters:
      - in: path
        name: reservaId
        required: true
        schema:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^[A-Za-z0-9_-]+$"
      - in: header
        name: If-None-Match
        required: false
        schema:
          type: string
          maxLength: 4096
          minLength: 0
      responses:
        "200":
          content:
            application/json:
              schema:
                $ref: "#/components/schemas/ReservaResponse"
          description: Reserva vigente
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            ETag:
              schema:
                type: string
              style: simple
        "304":
          description: Representación sin cambios; sin cuerpo y no-store
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            ETag:
              schema:
                type: string
              style: simple
        "400":
          $ref: "#/components/responses/SolicitudInvalida"
        "404":
          $ref: "#/components/responses/NoEncontrado"
        default:
          $ref: "#/components/responses/ErrorServicio"
      summary: Obtener una reserva
      tags:
      - Reservas
    put:
      description: "Reemplaza itinerario y pasajeros; propietario inmutable. If-Match\
        \ debe ser el ETag fuerte completo de la lectura previa. No se aceptan listas,\
        \ comodín ni tags débiles. Falta/formato inválido: 400; desactualizado: 409\
        \ por decisión contractual. Una cancelada no admite cambios. Sin cambios devuelve\
        \ misma revisión; no genera evento adicional."
      operationId: actualizarReserva
      parameters:
      - in: path
        name: reservaId
        required: true
        schema:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^[A-Za-z0-9_-]+$"
      - in: header
        name: If-Match
        required: true
        schema:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^\"[0-9]+-[a-f0-9]{64}\"$"
      requestBody:
        content:
          application/json:
            schema:
              $ref: "#/components/schemas/ActualizarReservaRequest"
        required: true
      responses:
        "200":
          content:
            application/json:
              schema:
                $ref: "#/components/schemas/ReservaResponse"
          description: Reserva actualizada
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            ETag:
              schema:
                type: string
              style: simple
        "400":
          $ref: "#/components/responses/SolicitudInvalida"
        "404":
          $ref: "#/components/responses/NoEncontrado"
        "409":
          $ref: "#/components/responses/Conflicto"
        default:
          $ref: "#/components/responses/ErrorServicio"
      summary: Reemplazar los datos editables
      tags:
      - Reservas
components:
  responses:
    Conflicto:
      content:
        application/problem+json:
          schema:
            $ref: "#/components/schemas/ErrorResponse"
      description: "CLAVE_IDEMPOTENCIA_UTILIZADA, REVISION_DESACTUALIZADA o RESERVA_CANCELADA.\
        \ HTTP 409."
      headers:
        Cache-Control:
          schema:
            type: string
            enum:
            - no-store
    ErrorServicio:
      content:
        application/problem+json:
          schema:
            $ref: "#/components/schemas/ErrorResponse"
      description: "Error de protocolo HTTP, error interno o indisponibilidad. No\
        \ incluye mensajes internos."
      headers:
        Cache-Control:
          schema:
            type: string
            enum:
            - no-store
    NoEncontrado:
      content:
        application/problem+json:
          schema:
            $ref: "#/components/schemas/ErrorResponse"
      description: "Reserva, itinerario o pasajero inexistente. HTTP 404."
      headers:
        Cache-Control:
          schema:
            type: string
            enum:
            - no-store
    SolicitudInvalida:
      content:
        application/problem+json:
          schema:
            $ref: "#/components/schemas/ErrorResponse"
      description: "Datos, parámetros, JSON o cabeceras inválidos; usuario o aeropuerto\
        \ desconocido. HTTP 400."
      headers:
        Cache-Control:
          schema:
            type: string
            enum:
            - no-store
  schemas:
    ActualizarReservaRequest:
      type: object
      additionalProperties: false
      properties:
        itinerarioId:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^[A-Za-z0-9_-]+$"
        pasajeroIds:
          type: array
          items:
            type: string
            maxLength: 128
            minLength: 0
            pattern: "^[A-Za-z0-9_-]+$"
          minItems: 1
          uniqueItems: true
      required:
      - itinerarioId
      - pasajeroIds
    CrearReservaRequest:
      type: object
      additionalProperties: false
      properties:
        itinerarioId:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^[A-Za-z0-9_-]+$"
        pasajeroIds:
          type: array
          items:
            type: string
            maxLength: 128
            minLength: 0
            pattern: "^[A-Za-z0-9_-]+$"
          minItems: 1
          uniqueItems: true
        usuarioId:
          type: string
          maxLength: 128
          minLength: 0
          pattern: "^[A-Za-z0-9_-]+$"
      required:
      - itinerarioId
      - pasajeroIds
      - usuarioId
    DetalleError:
      type: object
      properties:
        campo:
          type: string
        mensaje:
          type: string
      required:
      - campo
      - mensaje
    ErrorResponse:
      type: object
      properties:
        codigo:
          type: string
        detail:
          type: string
        detalles:
          type: array
          items:
            $ref: "#/components/schemas/DetalleError"
        instance:
          type: string
          format: uri
        status:
          type: integer
          format: int32
          maximum: 599
          minimum: 400
        title:
          type: string
        type:
          type: string
          format: uri
      required:
      - codigo
      - detail
      - instance
      - status
      - title
      - type
    EstadoReserva:
      type: string
      enum:
      - ACTIVA
      - CANCELADA
    ItinerarioResponse:
      type: object
      properties:
        id:
          type: string
        precio:
          $ref: "#/components/schemas/PrecioResponse"
        segmentos:
          type: array
          description: Orden ascendente; id y orden únicos dentro del itinerario.
          items:
            $ref: "#/components/schemas/SegmentoResponse"
          minItems: 1
      required:
      - id
      - precio
      - segmentos
    PaginaReservasResponse:
      type: object
      properties:
        items:
          type: array
          items:
            $ref: "#/components/schemas/ReservaResponse"
          maxItems: 100
        siguienteCursor:
          type: string
          description: Cursor opaco; null al terminar.
          maxLength: 2048
          minLength: 1
          nullable: true
      required:
      - items
      - siguienteCursor
    PasajeroResponse:
      type: object
      properties:
        apellido:
          type: string
          example: Pérez
          maxLength: 100
          minLength: 1
        fechaNacimiento:
          type: string
          format: date
          example: 1990-01-01
        id:
          type: string
        nombre:
          type: string
          example: Ana
          maxLength: 100
          minLength: 1
      required:
      - apellido
      - fechaNacimiento
      - id
      - nombre
    PrecioResponse:
      type: object
      description: "Precio del itinerario, no implica un cobro ni multiplicación por\
        \ pasajeros."
      properties:
        importe:
          type: string
          example: "150.00"
          pattern: "^(0|[1-9][0-9]{0,9})\\.[0-9]{2}$"
        moneda:
          type: string
          example: PEN
          pattern: "^[A-Z]{3}$"
      required:
      - importe
      - moneda
    ReservaResponse:
      type: object
      properties:
        estado:
          $ref: "#/components/schemas/EstadoReserva"
        id:
          type: string
          example: "100"
          maxLength: 128
          minLength: 1
          pattern: "^[A-Za-z0-9_-]+$"
        itinerario:
          $ref: "#/components/schemas/ItinerarioResponse"
        pasajeros:
          type: array
          items:
            $ref: "#/components/schemas/PasajeroResponse"
          minItems: 1
        revision:
          type: string
          description: Revisión informativa; para modificar copiar el header ETag
            a If-Match.
          example: "0"
        usuario:
          $ref: "#/components/schemas/UsuarioResponse"
      required:
      - estado
      - id
      - itinerario
      - pasajeros
      - revision
      - usuario
    SegmentoResponse:
      type: object
      properties:
        aerolinea:
          type: string
          example: LATAM
          maxLength: 100
          minLength: 1
        destino:
          type: string
          example: CUZ
          maxLength: 10
          minLength: 1
        fechaVuelo:
          type: string
          format: date-time
          example: 2030-12-01T15:00:00Z
        id:
          type: string
        orden:
          type: integer
          format: int32
          minimum: 1
        origen:
          type: string
          example: LIM
          maxLength: 10
          minLength: 1
      required:
      - aerolinea
      - destino
      - fechaVuelo
      - id
      - orden
      - origen
    UsuarioResponse:
      type: object
      properties:
        id:
          type: string
          example: "10"
      required:
      - id
````

#### Modificado: `README.md`

````markdown
# Reservas de vuelos — API HTTP y arquitectura hexagonal

Java 21, Spring Boot 3.5.16, Maven, PostgreSQL, Spring Data JPA y Flyway. Importar `pom.xml` en el IDE.

La entrega HTTP está en [docs/07-adaptador-http.md](docs/07-adaptador-http.md) y el cliente externo original en [docs/08-adaptador-rest-externo.md](docs/08-adaptador-rest-externo.md). La entrega actual de caché está en [docs/10-cache.md](docs/10-cache.md), con decisiones en [ADR 0010](docs/adr/0010-cache-public-data-only.md).

## Caché y lecturas condicionales — etapa 10

Validación del 2 de noviembre de 2026: **BUILD SUCCESS**, 126 pruebas unitarias/de arquitectura y 21 de integración, sin fallos, errores ni omisiones. Se verificaron PostgreSQL y Redis reales en Docker, startup con Redis inaccesible, métricas, 304 y equivalencia completa del OpenAPI 1.2.0 generado.

El proveedor externo sigue desactivado por defecto. Cuando se habilita, `CachingAirportCatalog` consulta primero la caché; un hit evita llamar a la API. Sólo guarda códigos de aeropuerto y booleanos. TTL positivo: cinco minutos; negativo: treinta segundos. Capacidad: 1000 códigos, configurable hasta 10000. Esta política sustituye la política remote-first histórica de la etapa 08.

El backend por defecto es memoria local acotada con LRU. Redis compartido es opt-in mediante `AIRPORT_CACHE_REDIS_ENABLED=true`; configurar `spring.data.redis.host`, `port`, `username`, `password` y `ssl.enabled` externamente. No se requiere Redis para iniciar o ejecutar las pruebas unitarias. Si Redis está habilitado y falla, se va al origen; el error de caché no se propaga al cliente. Los presupuestos de 250 ms de Redis no modifican el cliente HTTP del catálogo, que continúa sin timeouts configurados ni reintentos.

`reservations.airport-cache.positive-ttl`, `negative-ttl`, `capacity` y `namespace` controlan los límites. Cambiar namespace al cambiar de proveedor o alcance de credenciales; todas las instancias que comparten catálogo deben usar los mismos límites y namespace. Las propiedades antiguas `reservations.airport-provider.cache-ttl/cache-capacity` pertenecen a la implementación histórica; la política actual se configura con `reservations.airport-cache.*`.

GET individual y listado aceptan `If-None-Match` y pueden responder 304 sin cuerpo. Siempre leen datos actuales en PostgreSQL. Reservas, pasajeros, pagos, páginas, versiones y claves de idempotencia **no se cachean**. Todos los endpoints de reservas y errores usan `Cache-Control: no-store`, incluido 304. El ahorro de 304 es de payload, no de SQL ni una autorización para almacenar datos sensibles. PUT/DELETE conservan lectura fresca, If-Match y locking optimista.

Métricas: `/actuator/metrics/reservations.cache.hits`, `.misses`, `.errors`, `.size`, `.evictions` e `.invalidations`. No incluyen códigos ni datos personales como tags. El tamaño Redis es la última observación, no una consulta remota por cada lectura de métricas. Con el proveedor desactivado no hay llamadas remotas ni tráfico por la caché; los contadores pueden permanecer en cero.

```powershell
# Pruebas sin Redis ni PostgreSQL
.\mvnw.cmd clean verify

# Pruebas completas: PostgreSQL y Redis locales en Docker
.\scripts\docker-dev.ps1 Test

# Redis local opcional para desarrollo (no habilita el proveedor externo)
docker --context desktop-linux compose --profile cache up -d --wait redis
```

Redis de desarrollo se publica sólo en `127.0.0.1:6380`, sin persistencia y con maxmemory de 8 MiB. Para usarlo en la aplicación, además de activar la caché Redis, configurar `spring.data.redis.port=6380`. El script Test pasa ese puerto a las pruebas y no cambia la configuración productiva. Los tests de integración borran únicamente sus namespaces aleatorios, nunca hacen FLUSHDB. El proveedor administrado, credenciales y cuotas siguen pendientes; no se contactó un servicio Redis externo real.

## Cliente de ciudades externo — historial de etapa 08

Validación del 2 de noviembre de 2026: **BUILD SUCCESS**, 112 pruebas unitarias/de arquitectura y 17 de integración contra PostgreSQL en Docker; cero fallos, errores u omisiones. También pasó la comparación del OpenAPI público existente con el runtime.

Se añadió `CityLookupClient` con implementación REST y el decorador `RemoteFirstAirportCatalog`, que respeta el puerto `AirportCatalog` existente. Está **desactivado por defecto**: todavía no hay proveedor, URL ni credenciales reales. Las pruebas sólo usan simulaciones y un servidor HTTP local.

En la etapa 08 se consultaba primero la API y la caché era un respaldo técnico. La etapa 10 sustituye esa política por cache-first para ahorrar consultas: un 200 sin resultados observado en un miss significa ciudad inexistente. Los errores 4xx/5xx siguen diferenciados y no se cachean; un fallo del origen en un miss devuelve ProblemDetail 503. Los 4xx técnicos no se trasladan como un 400 del consumidor.

No se configuran timeouts ni se realizan reintentos. Se limitan las llamadas simultáneas sin espera y se deshabilitan redirecciones del transporte. Esto contiene el impacto, pero una llamada que no responde puede seguir bloqueada: no se garantiza disponibilidad total sin un límite de duración. GET, listado y cancelación siguen independientes del catálogo externo. Consulta el documento de etapa 08 antes de integrar un proveedor real.

Validación del 1 de noviembre de 2026: `docker-dev.ps1 Test -MavenRepository .tools/repository` terminó en **BUILD SUCCESS**, con 72 pruebas unitarias/de arquitectura y 17 de integración, sin fallos, errores ni omisiones. Se usó PostgreSQL 18.6 en Docker Desktop, HTTP real en puerto aleatorio y comparación completa del contrato runtime con el YAML. También se verificaron Swagger UI en 8080 y la validez OpenAPI 3.0.3 del documento y sus ejemplos. Permanece el aviso de Flyway sobre PostgreSQL 18 descrito en el historial; no impidió la validación.

## API implementada — etapa 07

La especificación está en [docs/api/openapi.yaml](docs/api/openapi.yaml), en OpenAPI 3.0.3. Los cinco endpoints están implementados mediante DTOs propios, validación declarativa, mappers y errores `ProblemDetail`. La propiedad de una reserva no es editable. Springdoc genera automáticamente el contrato desde controllers y esquemas; la integración compara el documento completo del runtime con el YAML versionado, ignorando solamente el orden de las propiedades de objetos.

| Método | Ruta | Resultado |
| --- | --- | --- |
| POST | `/api/v1/reservas` | 201, Location y ETag; requiere Idempotency-Key |
| GET | `/api/v1/reservas/{reservaId}` | 200 y ETag; 404 si no existe |
| GET | `/api/v1/reservas` | 200, items y siguienteCursor; filtros usuarioId/estado, limite 1..100 |
| PUT | `/api/v1/reservas/{reservaId}` | 200 y ETag; reemplaza itinerarioId/pasajeroIds; requiere If-Match |
| DELETE | `/api/v1/reservas/{reservaId}` | 200 y ETag; cancelación lógica; requiere If-Match |

Tras ejecutar `docker-dev.ps1 Run`, abrir [Swagger UI](http://localhost:8080/swagger-ui/index.html), [OpenAPI JSON](http://localhost:8080/v3/api-docs) o [OpenAPI YAML](http://localhost:8080/v3/api-docs.yaml). `PORT` permite cambiar 8080. No se expone un endpoint de confirmación porque no existe en el contrato ni en los casos de uso del repositorio recibido.

El contrato pasa de 1.0.0 a 1.1.0 para incorporar los requisitos explícitos de esta etapa: `revisionEsperada` del cuerpo/query se sustituye por `If-Match`, y los errores anteriores por ProblemDetail (`type`, `title`, `status`, `detail`, `instance`, `codigo` y detalles opcionales). Son cambios incompatibles para clientes del documento de diseño anterior. Los IDs se transportan como cadenas; esta implementación admite enteros positivos decimales canónicos representables en Long. Los importes y la revisión también son cadenas; las fechas de vuelo son ISO-8601 UTC.

Copiar íntegramente el ETag recibido, incluyendo comillas, al header If-Match. Su hash cubre el DTO completo y la identidad del recurso. Headers faltantes o inválidos producen 400. ETag desactualizado produce **409 por requisito contractual**, en lugar del 412 habitual de HTTP. No se admiten tags débiles, comodines ni listas. La versión leída después de validar el tag se entrega al caso de uso y al locking de la base. Si otro escritor gana durante la operación, también se devuelve 409. Una reserva cancelada permanece consultable; repetir DELETE con su ETag vigente no crea otro evento.

La clave de idempotencia la genera el cliente. Su reutilización devuelve 409, incluso si el cuerpo coincide. Usuario o aeropuerto desconocido: 400; reserva, itinerario o pasajero inexistente: 404. Los errores de protocolo conservan sus estados (por ejemplo 405/415) con ProblemDetail. Los errores inesperados no revelan mensajes internos. No hay envío síncrono a notificaciones.

## Cambios respecto al proyecto recibido

El código recibido estaba en `domain` y `application`, con `BookingDetails`, UUID y puertos sin implementaciones; no contenía un stub en memoria ni clases Vuelo/Asiento. Se reemplazó por la estructura solicitada:

```text
com.example.reservations
  domain.model              Usuario, Pasajero, Segmento, ItinerarioSegmento, Itinerario, Reserva
  application.port.in      ReservationUseCases, ListReservationsUseCase, ReservationQuery, ReservationPage
  application.port.out     ReservationStore, BookingCatalog, AirportCatalog, NotificationGateway, ReservationQueryPort
  application.service      ReservationService, ListReservationsService, ReservationCursor
  domain.exception          Errores independientes del framework
  infrastructure.adapter.in.rest           Controllers, DTOs, mapper, ETags y manejo de errores
  infrastructure.adapter.out.persistence   Entidades JPA, repositorios internos, mapper y adaptadores
  infrastructure.adapter.out.airport       Catálogo explícito configurable para desarrollo
  infrastructure.adapter.out.notification  Reservado para worker de envío
  infrastructure.config                    Composición de los casos de uso y OpenAPI
```

Se conserva el paquete base real `com.example.reservations`. En esta etapa se trasladan los puertos/servicios desde domain hacia application y los adaptadores/configuración hacia infrastructure. Las firmas de escritura de ReservationUseCases se mantienen; sólo se añaden puertos puros de listado. No se agrega seguridad.

## PostgreSQL con Docker Desktop en Windows 11

Docker ejecuta PostgreSQL dentro de un contenedor Linux. No hace falta iniciar ni instalar el servicio PostgreSQL de Windows. Docker Desktop debe estar abierto y usar **Linux containers** (backend WSL 2).

Desde la carpeta que contiene `pom.xml`:

```powershell
# Iniciar la base en Docker y esperar a que este lista
.\scripts\docker-dev.ps1 Up

# Iniciar la base si hace falta y arrancar Spring Boot con esa conexion
.\scripts\docker-dev.ps1 Run

# Ejecutar unitarias e integracion contra PostgreSQL de Docker
.\scripts\docker-dev.ps1 Test

# Consultar estado o detener sin borrar los datos
.\scripts\docker-dev.ps1 Status
.\scripts\docker-dev.ps1 Down
```

El script localiza Docker Desktop aunque una terminal abierta antes de instalarlo no tenga `docker.exe` en el PATH. Usa explicitamente el contexto local `desktop-linux`, sin cambiar el contexto global ni las variables permanentes de Windows. Si PowerShell bloquea un script descargado, se puede ejecutar con `powershell -ExecutionPolicy Bypass -File .\scripts\docker-dev.ps1 Up`; la politica cambia solamente para ese proceso.

La conexión por defecto es `jdbc:postgresql://127.0.0.1:5433/reservations`, usuario `reservations` y contraseña de desarrollo `reservations_dev`. El puerto 5433 evita usar el puerto habitual 5432 de una instalación local. Compose expone el puerto sólo en localhost y conserva los datos en el volumen `postgres_data`, montado en `/var/lib/postgresql` para PostgreSQL 18.

Para personalizar la base, copiar `.env.example` a `.env` antes del primer arranque y ajustar `DB_NAME`, `DB_USER`, `DB_PASSWORD` y `DB_PORT`. El script obtiene la configuración efectiva de Compose y pasa la misma URL y credenciales a Spring y a las pruebas. Cambiar usuario/contraseña en `.env` no modifica las credenciales de un volumen ya inicializado; no se elimina ningún volumen automáticamente.

`Run` usa `AIRPORT_CODES` del entorno y, si no está definido, los códigos de desarrollo `LIM,CUZ,AQP`. Al finalizar restaura el entorno anterior. Desde el IDE se pueden usar los valores de conexión por defecto o configurar sus variables manualmente. Spring no carga `.env` por sí solo.

El contexto aplica Flyway y ejecuta `ddl-auto=validate`. Arranca Tomcat y permanece atendiendo HTTP hasta Ctrl+C. El contenedor de base de datos permanece encendido. No se crean datos maestros de ejemplo; los IDs de usuario, itinerario y pasajeros deben existir antes de crear una reserva. Las pruebas preparan sus propios maestros en un esquema aislado.

La acción `Test` ejecuta las pruebas en un esquema temporal propio dentro del contenedor de Compose y lo elimina al terminar; no borra las tablas de la aplicación. No usa la instalación de PostgreSQL de Windows. La opción avanzada de ejecutar `mvnw -Pintegration verify` sin variables `TEST_DATABASE_*` conserva el soporte Testcontainers para contenedores efímeros.

Referencia: [Docker Desktop para Windows](https://docs.docker.com/desktop/setup/install/windows-install/).

## Migraciones y diferencias con el DDL adjunto

- `V1__normalized_booking_model.sql`: reproduce las siete tablas, claves, restricciones e índices del DDL adjunto.
- `V2__currency_version_status_and_outbox.sql`: añade `itinerario.moneda`, `reserva.estado`, `reserva.version` y la outbox transaccional.

El adjunto no incluía moneda ni locking optimista, aunque se mencionan en la tarea. Estas extensiones quedan separadas y explícitas. V1/V2 están preparadas para una base nueva. Si ya existe una base sin historial Flyway, se requiere revisar su esquema y establecer un baseline de manera controlada. No se activa `baseline-on-migrate` automáticamente.

Si V1 ya contiene itinerarios, V2 necesita una migración de datos previa que asigne su moneda real; no se inventa una moneda por defecto. No se deben modificar migraciones ya aplicadas.

El DDL original usa `TIMESTAMP` sin zona para segmentos. Se mapea a `LocalDateTime` y se adopta la convención UTC. Los productores de datos maestros deben respetarla. Los eventos utilizan `Instant` y `TIMESTAMP WITH TIME ZONE`. El mapeo JDBC directo de java.time evita desplazar las fechas locales por la zona horaria de la JVM; una prueba comprueba lectura y escritura exactas.

## Dominio y relaciones

- IDs `Long` corresponden a `BIGINT GENERATED ALWAYS AS IDENTITY`. Sólo una reserva nueva tiene ID nulo.
- Reserva tiene un usuario, un itinerario y varios pasajeros. Cancelación lógica mediante estado; no hay borrado físico.
- Precio usa `BigDecimal` con dos decimales, hasta `NUMERIC(12,2)`, y moneda de tres letras mayúsculas.
- Segmentos compartidos mediante `itinerario_segmento`, mapeado con entidad y clave embebida. El orden es positivo, único por itinerario y no tiene que ser contiguo.
- `reserva_pasajero` usa `@ManyToMany` sin cascadas. No requiere una clase JPA adicional porque sólo contiene las dos FKs de la relación.
- Los snapshots de dominio son inmutables. El mapper ordena segmentos y pasajeros; ningún puerto expone entidades JPA.
- Crear/modificar resuelve IDs desde el catálogo persistido y valida fechas futuras y aeropuertos de todos los segmentos. No acepta precios o pasajeros arbitrarios desde el consumidor.
- No se crean, modifican ni eliminan maestros en cascada al guardar reservas. El mapeo inverso de maestros está disponible para futuras importaciones, pero no constituye un API de CRUD de maestros.

Los puertos cambian lo necesario para el nuevo modelo: UUID pasa a Long, `DatosReserva` contiene las referencias N:M, la creación recibe clave de idempotencia y `saveWithEvent` retorna la reserva con su ID generado. Se añade `BookingCatalog` para resolver referencias existentes. `DatosReserva` es un comando interno, no un DTO REST.

## Concurrencia e idempotencia

`UNIQUE(idempotency_key)` es global, igual al DDL. Dos creaciones con la misma clave tienen un ganador; la otra produce `DuplicateReservationException`. No se devuelve automáticamente una reserva previa ni se afirma que las solicitudes tienen el mismo contenido. Otra clave permite legítimamente otra reserva del mismo usuario e itinerario.

`@Version` protege la raíz Reserva. El servicio comprueba la versión esperada y Hibernate incluye la versión en el UPDATE. Un cambio exclusivo en la colección de pasajeros también incrementa la versión. Una operación sin cambios no escribe ni genera evento. Una cancelación repetida con la versión actual es idempotente; con versión antigua produce conflicto.

El adaptador ejecuta una transacción propia (`REQUIRES_NEW`) y captura también errores del commit. Es la unidad de trabajo completa; no debe envolverse esperando que participe en otra transacción de escritura. Se mantiene la reserva y su evento outbox de forma atómica. Una violación distinta de `uq_reserva_idempotency` no se confunde con un duplicado de solicitud.

No hay envío síncrono a notificaciones. La outbox conserva un snapshot JSONB con el ID real y versión persistida. Un worker futuro deberá implementar entrega al menos una vez, confirmación, backoff, reclamación por lease y deduplicación por eventId. Ese worker no forma parte de esta etapa.

## Volumen y consultas

Se conservan los cuatro índices de FKs del DDL y se añade un índice parcial para eventos pendientes. Asociaciones LAZY, proyecciones a dominio dentro de la transacción, `open-in-view=false`, fetch graph por ID y batch fetch evitan traer tablas completas.

No se expone `findAll()` en los puertos. El listado pagina por ID ascendente con cursor y obtiene como máximo limite+1 IDs antes de cargar asociaciones. Cada página usa una transacción de lectura REPEATABLE_READ; no pagina un join-fetch de colecciones. Los cursores están ligados a filtros y límite; no son credenciales ni conservan una instantánea entre páginas. Un cursor inválido o incompatible produce 400. La aplicación no importa Page ni Specification. El pool de 10 conexiones es una base configurable, no una prueba de capacidad para 100k registros ni una garantía de rendimiento.

El locking actual protege reservas; cambios concurrentes en datos maestros, inventario, asientos o sobreventa requieren reglas adicionales que no se han inventado aquí.

## Pruebas

```powershell
# Unitarias y reglas de arquitectura; no requieren base ni Docker
.\mvnw.cmd clean verify

# Además: PostgreSQL real mediante Testcontainers (Docker activo)
.\mvnw.cmd -Pintegration clean verify
```

También puede ejecutarse la misma suite contra PostgreSQL disponible:

```powershell
$env:TEST_DATABASE_URL='jdbc:postgresql://localhost:5433/reservations'
$env:TEST_DATABASE_USER='reservations'
$env:TEST_DATABASE_PASSWORD='reservations_dev'
.\mvnw.cmd -Pintegration clean verify
```

La suite crea un esquema aleatorio propio y lo elimina al finalizar. No trunca tablas fuera de él. Si no se proporciona `TEST_DATABASE_URL`, Testcontainers inicia PostgreSQL 18; la ausencia de Docker hace fallar la suite de integración, no la omite silenciosamente.

Se verifican migraciones, validación Hibernate, relaciones compartidas, orden, restricciones, conflictos concurrentes reales, versión al cambiar pasajeros, rollback de altas/actualizaciones si falla la outbox y consultas acotadas. Los slices HTTP mockean sólo los puertos de entrada y comprueban validaciones, códigos, headers y sanitización. La integración arranca Tomcat en puerto aleatorio y ejercita HTTP real, listado, carreras de creación/escritura, Swagger y equivalencia completa del contrato. Las reglas ArchUnit impiden Spring/JPA en domain/application, Web fuera de infrastructure, entidades JPA fuera de persistencia y dependencias de controllers hacia servicios concretos o adaptadores de salida.

## Fuera de alcance

Autenticación, autorización, CORS específico de clientes, CRUD/importación de maestros, confirmación de reservas, pagos, inventario/asientos, sobreventa, cambios concurrentes de maestros y worker de entrega de notificaciones. La outbox registra eventos atómicamente pero no los envía todavía. No se ejecutó una prueba de carga de 100k registros. Los snapshots históricos de las etapas 05/06 no describen los paquetes y endpoints actuales.

Resultados: `target/surefire-reports` (unitarias) y `target/failsafe-reports` (integración). Cobertura: `target/site/jacoco/index.html`. La prueba de integración sustituye al antiguo test de arranque sin base, que ya no representa la aplicación con JPA.

## Fuentes técnicas

- [Spring Data JPA: persistencia y detección de entidades nuevas](https://docs.spring.io/spring-data/jpa/reference/jpa/entity-persistence.html)
- [Hibernate ORM 6.6: asociaciones y locking optimista](https://docs.hibernate.org/orm/6.6/userguide/html_single/)
- [Testcontainers: PostgreSQL](https://java.testcontainers.org/modules/databases/postgres/)



## Validación realizada — 27 de octubre de 2026

- Java 21.0.12.1, PostgreSQL 18.4 en instancia temporal aislada.
- Maven `-Pintegration verify`: BUILD SUCCESS.
- 41 pruebas unitarias/de arquitectura y 13 pruebas de integración; cero fallos, errores u omisiones.
- Migraciones V1/V2 aplicadas y esquema validado por Hibernate al arrancar el contexto completo.
- Regresión temporal verificada: lectura/escritura de TIMESTAMP sin desplazamiento de hora.
- La instancia temporal se detuvo al terminar.
- En la validación del 27 de octubre Docker no estaba disponible: el arranque de Compose y la ruta automática de Testcontainers no se ejecutaron. La suite de integración sí se ejecutó con PostgreSQL real mediante TEST_DATABASE_URL.
- Flyway 11.7.2, gestionado por Spring Boot, emite un aviso de que su versión declara compatibilidad probada hasta PostgreSQL 17. Las migraciones y pruebas sobre PostgreSQL 18.4 finalizaron correctamente; el aviso permanece visible.

El documento `docs/05-alineacion-dominio-persistencia.md` contiene el inventario agrupado y el contenido completo de los archivos entregados.


## Validación con Docker Desktop — 29 de octubre de 2026

- Docker Desktop 4.97.0, motor Linux 29.9.2 y Compose 5.6.1.
- `docker-dev.ps1 Up`: imagen descargada, volumen creado y contenedor saludable en `127.0.0.1:5433`.
- `docker-dev.ps1 Test`: 41 pruebas unitarias/de arquitectura y 13 de integración contra PostgreSQL 18.6 en Docker; cero fallos, errores u omisiones.
- `docker-dev.ps1 Run`: arranque correcto, V1/V2 aplicadas al esquema public de la base reservations y validación Hibernate correcta.
- El contenedor queda encendido y conserva los datos. No se utilizó ni modificó el servicio PostgreSQL instalado en Windows.
- Permanece el aviso de compatibilidad de Flyway con PostgreSQL 18 descrito arriba; no impidió las migraciones ni las pruebas.
- La validación utilizó la base de Compose; no se ejecutó la ruta alternativa de contenedores efímeros de Testcontainers.
````

### Principal: com.example.reservations.infrastructure.adapter.in.rest

#### Modificado: `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationController.java`

````java
package com.example.reservations.infrastructure.adapter.in.rest;
import com.example.reservations.application.port.in.*;
import com.example.reservations.domain.model.Reserva;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.*;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.net.URI;

@RestController
@RequestMapping(value = "/api/v1/reservas", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Reservas", description = "Creación, consulta, modificación y cancelación de reservas")
public class ReservationController {
    private final ReservationUseCases reservations;
    private final ListReservationsUseCase listing;
    private final ReservationHttpMapper mapper;
    private final ReservationEtags etags;
    public ReservationController(ReservationUseCases reservations, ListReservationsUseCase listing,
                                 ReservationHttpMapper mapper, ReservationEtags etags) {
        this.reservations = reservations; this.listing = listing; this.mapper = mapper; this.etags = etags;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "crearReserva", summary = "Crear una reserva",
            description = "Referencias existentes. Idempotency-Key es global: reutilizar una clave confirmada devuelve 409, incluso con el mismo cuerpo. No se crean maestros. Valida aeropuertos y fechas futuras. Notificación asíncrona.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Reserva creada",
                headers = {@Header(name = "Location", schema = @Schema(type = "string"), description = "URI de la reserva"),
                           @Header(name = "ETag", schema = @Schema(type = "string"), description = "Copiar a If-Match para modificar")},
                content = @Content(schema = @Schema(implementation = ReservaResponse.class))),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/SolicitudInvalida"),
        @ApiResponse(responseCode = "404", ref = "#/components/responses/NoEncontrado"),
        @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflicto"),
        @ApiResponse(responseCode = "default", ref = "#/components/responses/ErrorServicio")})
    public ResponseEntity<ReservaResponse> create(
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) @Pattern(regexp = "^[A-Za-z0-9._:-]+$")
            @Parameter(description = "Clave única de la operación, generada por el cliente.", required = true) String key,
            @Valid @RequestBody CrearReservaRequest request) {
        ReservaResponse response = mapper.toResponse(reservations.create(mapper.toCommand(request), key));
        return ResponseEntity.created(URI.create("/api/v1/reservas/" + response.id()))
                .eTag(etags.of(response)).cacheControl(CacheControl.noStore()).body(response);
    }

    @GetMapping("/{reservaId}")
    @Operation(operationId = "obtenerReserva", summary = "Obtener una reserva",
            description = "Incluye canceladas. Siempre lee el origen. If-None-Match coincidente devuelve 304 sin cuerpo. Cache-Control: no-store; el ETag no autoriza almacenar datos sensibles.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Reserva vigente",
                headers = @Header(name = "ETag", schema = @Schema(type = "string")),
                content = @Content(schema = @Schema(implementation = ReservaResponse.class))),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/SolicitudInvalida"),
        @ApiResponse(responseCode = "404", ref = "#/components/responses/NoEncontrado"),
        @ApiResponse(responseCode = "default", ref = "#/components/responses/ErrorServicio")})
    @ApiResponse(responseCode = "304", description = "Representación sin cambios; sin cuerpo y no-store",
            headers = @Header(name = "ETag", schema = @Schema(type = "string")), content = @Content)
    public ResponseEntity<ReservaResponse> get(
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String reservaId,
            @RequestHeader(value = "If-None-Match", required = false) @Size(max = 4096) String ifNoneMatch) {
        var response = mapper.toResponse(reservations.find(mapper.id(reservaId)));
        return conditional(response, etags.of(response), ifNoneMatch);
    }

    @GetMapping
    @Operation(operationId = "listarReservas", summary = "Listar reservas con cursor",
            description = "Filtros AND; incluye canceladas si no se filtra estado. Orden estable de alta ascendente. Cursores ligados a filtros y límite, sin instantánea entre páginas. Cursor inválido/incompatible: 400. Sin coincidencias: 200 con items vacío.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Página de reservas",
                content = @Content(schema = @Schema(implementation = PaginaReservasResponse.class))),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/SolicitudInvalida"),
        @ApiResponse(responseCode = "default", ref = "#/components/responses/ErrorServicio")})
    @ApiResponse(responseCode = "304", description = "Página sin cambios; sin cuerpo y no-store",
            headers = @Header(name = "ETag", schema = @Schema(type = "string")), content = @Content)
    public ResponseEntity<PaginaReservasResponse> list(
            @RequestParam(required = false) @Size(min = 1, max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String usuarioId,
            @RequestParam(required = false) EstadoReserva estado,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limite,
            @RequestParam(required = false) @Size(min = 1, max = 2048) String cursor,
            @RequestHeader(value = "If-None-Match", required = false) @Size(max = 4096) String ifNoneMatch) {
        var response = mapper.toResponse(listing.list(new ReservationQuery(usuarioId == null ? null : mapper.id(usuarioId),
                estado == null ? null : Reserva.Estado.valueOf(estado.name()), limite, cursor)));
        return conditional(response, etags.of(response), ifNoneMatch);
    }

    @PutMapping(value = "/{reservaId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "actualizarReserva", summary = "Reemplazar los datos editables",
            description = "Reemplaza itinerario y pasajeros; propietario inmutable. If-Match debe ser el ETag fuerte completo de la lectura previa. No se aceptan listas, comodín ni tags débiles. Falta/formato inválido: 400; desactualizado: 409 por decisión contractual. Una cancelada no admite cambios. Sin cambios devuelve misma revisión; no genera evento adicional.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Reserva actualizada",
                headers = @Header(name = "ETag", schema = @Schema(type = "string")),
                content = @Content(schema = @Schema(implementation = ReservaResponse.class))),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/SolicitudInvalida"),
        @ApiResponse(responseCode = "404", ref = "#/components/responses/NoEncontrado"),
        @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflicto"),
        @ApiResponse(responseCode = "default", ref = "#/components/responses/ErrorServicio")})
    public ResponseEntity<ReservaResponse> modify(
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String reservaId,
            @RequestHeader("If-Match") @Size(max = 128) @Pattern(regexp = ReservationEtags.PATTERN) String ifMatch,
            @Valid @RequestBody ActualizarReservaRequest request) {
        long id = mapper.id(reservaId);
        // Convertir y validar también los IDs antes de invocar un puerto.
        Datos validated = new Datos(mapper.id(request.itinerarioId()),
                request.pasajeroIds().stream().map(mapper::id).collect(java.util.stream.Collectors.toSet()));
        Reserva current = reservations.find(id);
        etags.requireMatch(ifMatch, mapper.toResponse(current));
        return ok(reservations.modify(id, current.version(),
                new com.example.reservations.domain.model.DatosReserva(current.usuario().id(), validated.itinerary(), validated.passengers())));
    }

    @DeleteMapping("/{reservaId}")
    @Operation(operationId = "cancelarReserva", summary = "Cancelar una reserva",
            description = "Cancelación lógica, sin cuerpo. Exige If-Match fuerte vigente; ausencia/formato inválido: 400; desactualizado: 409. Repetir con ETag vigente devuelve 200 sin nuevo evento. Conserva el recurso para GET.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Reserva cancelada",
                headers = @Header(name = "ETag", schema = @Schema(type = "string")),
                content = @Content(schema = @Schema(implementation = ReservaResponse.class))),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/SolicitudInvalida"),
        @ApiResponse(responseCode = "404", ref = "#/components/responses/NoEncontrado"),
        @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflicto"),
        @ApiResponse(responseCode = "default", ref = "#/components/responses/ErrorServicio")})
    public ResponseEntity<ReservaResponse> cancel(
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String reservaId,
            @RequestHeader("If-Match") @Size(max = 128) @Pattern(regexp = ReservationEtags.PATTERN) String ifMatch) {
        Reserva current = reservations.find(mapper.id(reservaId));
        etags.requireMatch(ifMatch, mapper.toResponse(current));
        return ok(reservations.cancel(current.id(), current.version()));
    }

    private ResponseEntity<ReservaResponse> ok(Reserva reserva) {
        ReservaResponse response = mapper.toResponse(reserva);
        return ResponseEntity.ok().eTag(etags.of(response)).cacheControl(CacheControl.noStore()).body(response);
    }
    private <T> ResponseEntity<T> conditional(T body, String tag, String ifNoneMatch) {
        boolean unchanged = etags.notModified(ifNoneMatch, tag);
        var response = ResponseEntity.status(unchanged ? 304 : 200)
                .eTag(tag).cacheControl(CacheControl.noStore());
        return unchanged ? response.build() : response.body(body);
    }
    private record Datos(long itinerary, java.util.Set<Long> passengers) {}
}
````

#### Modificado: `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationEtags.java`

````java
package com.example.reservations.infrastructure.adapter.in.rest;
import com.example.reservations.domain.exception.VersionConflictException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import java.security.*;
import java.util.HexFormat;
@Component
public class ReservationEtags {
    public static final String PATTERN = "^\"[0-9]+-[a-f0-9]{64}\"$";
    private final ObjectMapper json;
    public ReservationEtags(ObjectMapper json) { this.json = json; }
    public String of(ReservaResponse response) {
        return hash(response, response.revision());
    }
    public String of(PaginaReservasResponse response) { return hash(response, "page"); }
    private String hash(Object response, String prefix) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(response));
            return "\"" + prefix + "-" + HexFormat.of().formatHex(hash) + "\"";
        } catch (NoSuchAlgorithmException | JsonProcessingException ex) {
            throw new IllegalStateException("No se pudo generar el ETag", ex);
        }
    }
    public boolean notModified(String ifNoneMatch, String current) {
        if (ifNoneMatch == null) return false;
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.setIfNoneMatch(ifNoneMatch);
        return headers.getIfNoneMatch().stream().anyMatch(tag -> tag.equals("*")
                || (tag.startsWith("W/") ? tag.substring(2) : tag).equals(current));
    }
    public void requireMatch(String header, ReservaResponse current) {
        if (header == null || !header.matches(PATTERN)) throw new IllegalArgumentException("If-Match inválido");
        if (!of(current).equals(header)) throw new VersionConflictException();
    }
}
````

### Principal: com.example.reservations.infrastructure.adapter.out.airport

#### Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/airport/CachingAirportCatalog.java`

````java
package com.example.reservations.infrastructure.adapter.out.airport;

import com.example.reservations.application.port.out.AirportCatalog;
import com.example.reservations.infrastructure.adapter.out.cache.AirportExistenceCache;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** Decorador cache-first. Coalesce cargas por código sólo en esta instancia. No cachea errores. */
public final class CachingAirportCatalog implements AirportCatalog {
    private final AirportCatalog origin;
    private final AirportExistenceCache cache;
    private final ConcurrentMap<String, CompletableFuture<Boolean>> loading = new ConcurrentHashMap<>();
    private final AtomicLong generation = new AtomicLong();
    public CachingAirportCatalog(AirportCatalog origin, AirportExistenceCache cache) {
        this.origin = java.util.Objects.requireNonNull(origin); this.cache = java.util.Objects.requireNonNull(cache);
    }
    @Override public boolean exists(String code) {
        var cached = cache.get(code);
        if (cached.isPresent()) return cached.get();
        var mine = new CompletableFuture<Boolean>();
        var running = loading.putIfAbsent(code, mine);
        if (running != null) {
            try { return running.join(); }
            catch (CompletionException ex) { if (ex.getCause() instanceof RuntimeException cause) throw cause; throw ex; }
        }
        long before = generation.get();
        try {
            // Cierra la carrera con una carga que terminó entre el primer miss y putIfAbsent.
            cached = cache.get(code);
            boolean value = cached.isPresent() ? cached.get() : origin.exists(code);
            synchronized (generation) {
                if (before == generation.get() && cached.isEmpty()) cache.put(code, value);
            }
            mine.complete(value);
            return value;
        } catch (RuntimeException | Error ex) { mine.completeExceptionally(ex); throw ex; }
        finally { loading.remove(code, mine); }
    }
    /** Uso interno futuro al escribir maestros; no se expone como endpoint sin seguridad. */
    public void invalidate(String code) {
        synchronized (generation) { generation.incrementAndGet(); cache.invalidate(code); }
    }
}
````

#### Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/airport/BoundedRemoteAirportCatalog.java`

````java
package com.example.reservations.infrastructure.adapter.out.airport;
import com.example.reservations.application.port.out.AirportCatalog;
import com.example.reservations.application.exception.ExternalCatalogException;
import java.util.concurrent.Semaphore;
public final class BoundedRemoteAirportCatalog implements AirportCatalog {
    private final CityLookupClient client;
    private final Semaphore permits;
    public BoundedRemoteAirportCatalog(CityLookupClient client, int maxConcurrent) {
        if (maxConcurrent < 1) throw new IllegalArgumentException("Límite inválido");
        this.client = java.util.Objects.requireNonNull(client); permits = new Semaphore(maxConcurrent);
    }
    @Override public boolean exists(String code) {
        if (!permits.tryAcquire()) throw new ExternalCatalogException(ExternalCatalogException.Kind.SATURATED, null);
        try { return client.exists(code); } finally { permits.release(); }
    }
}
````

### Principal: com.example.reservations.infrastructure.adapter.out.cache

#### Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/cache/AirportExistenceCache.java`

````java
package com.example.reservations.infrastructure.adapter.out.cache;

import java.util.Optional;

/** Sólo códigos públicos y booleanos. Nunca admite reservas, pasajeros, pagos ni DTOs arbitrarios. */
public interface AirportExistenceCache {
    Optional<Boolean> get(String code);
    void put(String code, boolean exists);
    void invalidate(String code);
    long size();
    long evictions();
    static void validateCode(String code) {
        if (code == null || !code.matches("[A-Za-z0-9_-]{1,10}"))
            throw new IllegalArgumentException("Código de aeropuerto inválido");
    }
}
````

#### Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/cache/MemoryAirportExistenceCache.java`

````java
package com.example.reservations.infrastructure.adapter.out.cache;

import java.time.*;
import java.util.*;

public final class MemoryAirportExistenceCache implements AirportExistenceCache {
    private record Entry(boolean exists, Instant expires) {}
    private final Map<String, Entry> values = new LinkedHashMap<>(16, .75f, true);
    private final Clock clock;
    private final Duration positiveTtl, negativeTtl;
    private final int capacity;
    private long evictions;
    public MemoryAirportExistenceCache(Clock clock, Duration positiveTtl, Duration negativeTtl, int capacity) {
        this.clock = Objects.requireNonNull(clock);
        this.positiveTtl = Objects.requireNonNull(positiveTtl);
        this.negativeTtl = Objects.requireNonNull(negativeTtl);
        if (positiveTtl.toMillis() < 1 || negativeTtl.toMillis() < 1 || capacity < 1)
            throw new IllegalArgumentException("Límites de caché inválidos");
        this.capacity = capacity;
    }
    private void expire() {
        Instant now = clock.instant();
        int before = values.size();
        values.values().removeIf(e -> !now.isBefore(e.expires()));
        evictions += before - values.size();
    }
    @Override public synchronized Optional<Boolean> get(String code) {
        AirportExistenceCache.validateCode(code);
        Entry entry = values.get(code);
        if (entry != null && !clock.instant().isBefore(entry.expires())) {
            values.remove(code); evictions++; return Optional.empty();
        }
        return entry == null ? Optional.empty() : Optional.of(entry.exists());
    }
    @Override public synchronized void put(String code, boolean exists) {
        AirportExistenceCache.validateCode(code); expire();
        values.put(code, new Entry(exists, clock.instant().plus(exists ? positiveTtl : negativeTtl)));
        if (values.size() > capacity) { values.remove(values.keySet().iterator().next()); evictions++; }
    }
    @Override public synchronized void invalidate(String code) { AirportExistenceCache.validateCode(code); values.remove(code); }
    @Override public synchronized long size() { expire(); return values.size(); }
    @Override public synchronized long evictions() { return evictions; }
}
````

#### Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/cache/RedisAirportExistenceCache.java`

````java
package com.example.reservations.infrastructure.adapter.out.cache;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Dos claves por namespace: hash de booleanos y zset de vencimientos. Scripts atómicos y capacidad global. */
public final class RedisAirportExistenceCache implements AirportExistenceCache {
    private static final String SCRIPT = """
        local t = redis.call('TIME')
        local now = t[1] * 1000 + math.floor(t[2] / 1000)
        local expired = redis.call('ZRANGEBYSCORE', KEYS[2], '-inf', now)
        local evicted = #expired
        for _, code in ipairs(expired) do
          redis.call('HDEL', KEYS[1], code)
          redis.call('ZREM', KEYS[2], code)
        end
        -- Una expulsión independiente de uno de los índices convierte el conjunto en miss seguro.
        if redis.call('HLEN', KEYS[1]) ~= redis.call('ZCARD', KEYS[2]) then
          redis.call('DEL', KEYS[1], KEYS[2])
        end
        local result = ''
        if ARGV[1] == 'put' then
          redis.call('HSET', KEYS[1], ARGV[2], ARGV[3])
          redis.call('ZADD', KEYS[2], now + tonumber(ARGV[4]), ARGV[2])
          local extra = redis.call('ZCARD', KEYS[2]) - tonumber(ARGV[5])
          if extra > 0 then
            local victims = redis.call('ZRANGE', KEYS[2], 0, extra - 1)
            for _, code in ipairs(victims) do
              redis.call('HDEL', KEYS[1], code)
              redis.call('ZREM', KEYS[2], code)
              evicted = evicted + 1
            end
          end
          -- Liberación total después de un período sin actividad. No renueva el TTL lógico de las entradas.
          redis.call('PEXPIRE', KEYS[1], ARGV[6])
          redis.call('PEXPIRE', KEYS[2], ARGV[6])
        elseif ARGV[1] == 'invalidate' then
          redis.call('HDEL', KEYS[1], ARGV[2])
          redis.call('ZREM', KEYS[2], ARGV[2])
        else
          if redis.call('ZSCORE', KEYS[2], ARGV[2]) then
            result = redis.call('HGET', KEYS[1], ARGV[2]) or ''
          end
        end
        return {result, redis.call('ZCARD', KEYS[2]), evicted}
        """;
    private static final DefaultRedisScript<List> COMMAND = new DefaultRedisScript<>(SCRIPT, List.class);
    private final StringRedisTemplate redis;
    private final List<String> keys;
    private final long positiveMillis, negativeMillis, idleMillis;
    private final int capacity;
    private final AtomicLong size = new AtomicLong(), evictions = new AtomicLong();
    public RedisAirportExistenceCache(StringRedisTemplate redis, String namespace, Duration positive, Duration negative, int capacity) {
        if (!namespace.matches("[a-zA-Z0-9_-]{1,64}") || positive.toMillis() < 1 || negative.toMillis() < 1 || capacity < 1)
            throw new IllegalArgumentException("Configuración Redis inválida");
        this.redis = Objects.requireNonNull(redis);
        this.keys = List.of("{" + namespace + "}:values", "{" + namespace + "}:expiry");
        this.positiveMillis = positive.toMillis(); this.negativeMillis = negative.toMillis();
        this.idleMillis = Math.max(positiveMillis, negativeMillis); this.capacity = capacity;
    }
    private String execute(String operation, String code, boolean value) {
        AirportExistenceCache.validateCode(code);
        List<?> result = redis.execute(COMMAND, keys, operation, code, value ? "1" : "0",
                Long.toString(value ? positiveMillis : negativeMillis), Integer.toString(capacity), Long.toString(idleMillis));
        if (result == null || result.size() != 3) throw new IllegalStateException("Resultado Redis inválido");
        size.set(((Number) result.get(1)).longValue());
        evictions.addAndGet(((Number) result.get(2)).longValue());
        return result.getFirst().toString();
    }
    @Override public Optional<Boolean> get(String code) {
        String value = execute("get", code, false);
        if (value.isEmpty()) return Optional.empty();
        if (!value.equals("0") && !value.equals("1")) throw new IllegalStateException("Valor Redis inválido");
        return Optional.of(value.equals("1"));
    }
    @Override public void put(String code, boolean exists) { execute("put", code, exists); }
    @Override public void invalidate(String code) { execute("invalidate", code, false); }
    /** Último tamaño observado globalmente; no hace I/O durante la lectura de métricas. */
    @Override public long size() { return size.get(); }
    @Override public long evictions() { return evictions.get(); }
}
````

#### Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/cache/ResilientAirportExistenceCache.java`

````java
package com.example.reservations.infrastructure.adapter.out.cache;

import io.micrometer.core.instrument.*;
import java.util.Optional;

/** Errores de Redis son misses, nunca una respuesta de negocio ni una excepción pública. */
public final class ResilientAirportExistenceCache implements AirportExistenceCache {
    private final AirportExistenceCache delegate;
    private final Counter hits, misses, errors, invalidations;
    public ResilientAirportExistenceCache(AirportExistenceCache delegate, MeterRegistry registry, String backend) {
        this.delegate = delegate;
        Tags tags = Tags.of("cache", "airport_existence", "backend", backend);
        hits = registry.counter("reservations.cache.hits", tags);
        misses = registry.counter("reservations.cache.misses", tags);
        errors = registry.counter("reservations.cache.errors", tags);
        invalidations = registry.counter("reservations.cache.invalidations", tags);
        Gauge.builder("reservations.cache.size", delegate, AirportExistenceCache::size).tags(tags).register(registry);
        FunctionCounter.builder("reservations.cache.evictions", delegate, AirportExistenceCache::evictions).tags(tags).register(registry);
    }
    @Override public Optional<Boolean> get(String code) {
        AirportExistenceCache.validateCode(code);
        Optional<Boolean> value;
        try { value = delegate.get(code); }
        catch (RuntimeException ex) { errors.increment(); value = Optional.empty(); }
        if (value.isPresent()) hits.increment(); else misses.increment();
        return value;
    }
    @Override public void put(String code, boolean exists) {
        AirportExistenceCache.validateCode(code);
        try { delegate.put(code, exists); } catch (RuntimeException ex) { errors.increment(); }
    }
    @Override public void invalidate(String code) {
        AirportExistenceCache.validateCode(code);
        try { delegate.invalidate(code); invalidations.increment(); } catch (RuntimeException ex) { errors.increment(); }
    }
    @Override public long size() { return delegate.size(); }
    @Override public long evictions() { return delegate.evictions(); }
}
````

### Principal: com.example.reservations.infrastructure.config

#### Nuevo: `src/main/java/com/example/reservations/infrastructure/config/AirportCacheProperties.java`

````java
package com.example.reservations.infrastructure.config;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import java.time.Duration;
@ConfigurationProperties("reservations.airport-cache")
public record AirportCacheProperties(@DefaultValue("false") boolean redisEnabled,
        @DefaultValue("airports-v1") String namespace, @DefaultValue("PT5M") Duration positiveTtl,
        @DefaultValue("PT30S") Duration negativeTtl, @DefaultValue("1000") int capacity) {
    public AirportCacheProperties {
        if (namespace == null || !namespace.matches("[A-Za-z0-9_-]{1,64}") || capacity < 1 || capacity > 10000
                || positiveTtl == null || positiveTtl.toMillis() < 1 || positiveTtl.compareTo(Duration.ofHours(1)) > 0
                || negativeTtl == null || negativeTtl.toMillis() < 1 || negativeTtl.compareTo(positiveTtl) > 0)
            throw new IllegalArgumentException("Configuración de caché inválida");
    }
}
````

#### Nuevo: `src/main/java/com/example/reservations/infrastructure/config/AirportCacheConfiguration.java`

````java
package com.example.reservations.infrastructure.config;
import com.example.reservations.infrastructure.adapter.out.cache.*;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.time.Clock;
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AirportCacheProperties.class)
@Import(AirportRedisConfiguration.class)
public class AirportCacheConfiguration {
    @Bean AirportExistenceCache airportExistenceCache(AirportCacheProperties properties, Clock clock,
            ObjectProvider<StringRedisTemplate> redis, ObjectProvider<MeterRegistry> registries) {
        AirportExistenceCache storage = properties.redisEnabled()
                ? new RedisAirportExistenceCache(redis.getObject(), properties.namespace(), properties.positiveTtl(), properties.negativeTtl(), properties.capacity())
                : new MemoryAirportExistenceCache(clock, properties.positiveTtl(), properties.negativeTtl(), properties.capacity());
        return new ResilientAirportExistenceCache(storage, registries.getIfAvailable(SimpleMeterRegistry::new), properties.redisEnabled() ? "redis" : "memory");
    }
}
````

#### Nuevo: `src/main/java/com/example/reservations/infrastructure/config/AirportRedisConfiguration.java`

````java
package com.example.reservations.infrastructure.config;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.connection.*;
import org.springframework.data.redis.connection.lettuce.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.time.Duration;
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "reservations.airport-cache", name = "redis-enabled", havingValue = "true")
@EnableConfigurationProperties(RedisProperties.class)
public class AirportRedisConfiguration {
    @Bean LettuceConnectionFactory airportRedisConnectionFactory(RedisProperties properties) {
        // Presupuestos de Redis únicamente; el cliente HTTP de ciudades no cambia sus timeouts.
        var options = ClientOptions.builder().socketOptions(SocketOptions.builder()
                .connectTimeout(properties.getConnectTimeout() == null ? Duration.ofMillis(250) : properties.getConnectTimeout()).build()).build();
        var builder = LettuceClientConfiguration.builder().clientOptions(options)
                .commandTimeout(properties.getTimeout() == null ? Duration.ofMillis(250) : properties.getTimeout());
        if (properties.getSsl().isEnabled()) builder.useSsl();
        var server = new RedisStandaloneConfiguration(properties.getHost(), properties.getPort());
        server.setDatabase(properties.getDatabase());
        server.setUsername(properties.getUsername());
        server.setPassword(RedisPassword.of(properties.getPassword()));
        return new LettuceConnectionFactory(server, builder.build());
    }
    @Bean StringRedisTemplate airportRedisTemplate(LettuceConnectionFactory airportRedisConnectionFactory) {
        return new StringRedisTemplate(airportRedisConnectionFactory);
    }
}
````

#### Modificado: `src/main/java/com/example/reservations/infrastructure/config/ReservationConfiguration.java`

````java
package com.example.reservations.infrastructure.config;
import com.example.reservations.infrastructure.adapter.out.airport.ConfiguredAirportCatalog;
import com.example.reservations.application.port.in.ReservationUseCases;
import com.example.reservations.application.port.out.*;
import com.example.reservations.application.service.ReservationService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import java.time.Clock;
import java.util.Arrays;
import java.util.stream.Collectors;
@Configuration(proxyBeanMethods = false)
@Import({AirportProviderConfiguration.class, AirportCacheConfiguration.class})
public class ReservationConfiguration {
    @Bean @ConditionalOnMissingBean
    Clock reservationClock() { return Clock.systemUTC(); }
    @Bean @ConditionalOnMissingBean(AirportCatalog.class)
    AirportCatalog airportCatalog(@Value("${reservations.airports:}") String airports,
            org.springframework.beans.factory.ObjectProvider<com.example.reservations.infrastructure.adapter.out.airport.CityLookupClient> remote,
            org.springframework.beans.factory.ObjectProvider<AirportProviderProperties> settings, Clock clock,
            com.example.reservations.infrastructure.adapter.out.cache.AirportExistenceCache cache) {
        var client = remote.getIfAvailable();
        if (client != null) {
            var properties = settings.getObject();
            return new com.example.reservations.infrastructure.adapter.out.airport.CachingAirportCatalog(
                    new com.example.reservations.infrastructure.adapter.out.airport.BoundedRemoteAirportCatalog(client, properties.maxConcurrent()), cache);
        }
        return new ConfiguredAirportCatalog(Arrays.stream(airports.split(","))
                .map(String::trim).filter(s -> !s.isEmpty()).collect(Collectors.toSet()));
    }
    @Bean
    com.example.reservations.application.port.in.ListReservationsUseCase listReservationsUseCase(ReservationQueryPort queryPort) {
        return new com.example.reservations.application.service.ListReservationsService(queryPort);
    }
    @Bean
    ReservationUseCases reservationUseCases(ReservationStore store, BookingCatalog catalog,
                                           AirportCatalog airports, Clock clock) {
        return new ReservationService(store, catalog, airports, clock);
    }
}
````

#### Modificado: `src/main/java/com/example/reservations/infrastructure/config/OpenApiConfiguration.java`

````java
package com.example.reservations.infrastructure.config;
import com.example.reservations.infrastructure.adapter.in.rest.ApiProblem;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.*;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.*;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.*;
import java.util.List;
@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {
    @Bean OpenAPI reservationOpenApi() {
        Components components = new Components();
        ModelConverters.getInstance().readAll(ApiProblem.class).forEach(components::addSchemas);
        components.addResponses("SolicitudInvalida", error("Datos, parámetros, JSON o cabeceras inválidos; usuario o aeropuerto desconocido. HTTP 400."));
        components.addResponses("NoEncontrado", error("Reserva, itinerario o pasajero inexistente. HTTP 404."));
        components.addResponses("Conflicto", error("CLAVE_IDEMPOTENCIA_UTILIZADA, REVISION_DESACTUALIZADA o RESERVA_CANCELADA. HTTP 409."));
        components.addResponses("ErrorServicio", error("Error de protocolo HTTP, error interno o indisponibilidad. No incluye mensajes internos."));
        return new OpenAPI().openapi("3.0.3")
                .info(new Info().title("API de reservas de vuelos").version("1.2.0")
                        .description("API sin seguridad en esta etapa. DTOs independientes del dominio. Fechas UTC; importes decimales como cadenas. ETag/If-Match para concurrencia. Las notificaciones se registran para entrega asíncrona."))
                .servers(List.of(new Server().url("/api/v1"))).components(components);
    }
    private ApiResponse error(String description) {
        return new ApiResponse().description(description).content(new Content().addMediaType("application/problem+json",
                new MediaType().schema(new Schema<>().$ref("#/components/schemas/ErrorResponse"))));
    }
    @Bean OpenApiCustomizer relativeReservationPaths() {
        return api -> {
            Paths paths = new Paths();
            api.getPaths().forEach((path, item) -> paths.addPathItem(
                    path.startsWith("/api/v1/") ? path.substring("/api/v1".length()) : path, item));
            api.setPaths(paths);
            api.setOpenapi("3.0.3");
            // swagger-core interpreta ejemplos decimales como números; preservar escala contractual.
            Schema<?> price = api.getComponents().getSchemas().get("PrecioResponse");
            price.getProperties().get("importe").setExample("150.00");
            api.getPaths().values().forEach(item -> item.readOperations().forEach(operation ->
                    operation.getResponses().values().stream().filter(response -> response.get$ref() == null).forEach(response ->
                            response.addHeaderObject("Cache-Control", new io.swagger.v3.oas.models.headers.Header()
                                    .description("No almacenar respuestas con datos sensibles")
                                    .schema(new StringSchema()._enum(java.util.List.of("no-store")))))));
            api.getComponents().getResponses().values().forEach(response -> response.addHeaderObject("Cache-Control",
                    new io.swagger.v3.oas.models.headers.Header().schema(new StringSchema()._enum(java.util.List.of("no-store")))));
        };
    }
}
````

### Pruebas: com.example.reservations

#### Modificado: `src/test/java/com/example/reservations/ArchitectureTest.java`

````java
package com.example.reservations;
import com.tngtech.archunit.junit.*;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
@AnalyzeClasses(packages = "com.example.reservations", importOptions = com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {
    @ArchTest static final ArchRule caches_stay_out_of_core = noClasses().that().resideInAnyPackage("..domain..", "..application..")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework.cache..", "org.springframework.data.redis..",
                    "io.lettuce..", "..infrastructure.adapter.out.cache..");
    @ArchTest static final ArchRule caches_cannot_accept_personal_models = noClasses().that().resideInAPackage("..infrastructure.adapter.out.cache..")
            .should().dependOnClassesThat().resideInAnyPackage("..domain.model..", "..infrastructure.adapter.in.rest..");
    @ArchTest static final ArchRule domain_is_pure = noClasses().that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "org.springframework..",
                    "..application..", "..infrastructure..");
    @ArchTest static final ArchRule application_is_pure = noClasses().that().resideInAPackage("..application..")
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "org.springframework..", "..infrastructure..");
    @ArchTest static final ArchRule jpa_does_not_escape = noClasses().that().resideOutsideOfPackage("..infrastructure.adapter.out.persistence..")
            .should().dependOnClassesThat().resideInAnyPackage("jakarta.persistence..", "..infrastructure.adapter.out.persistence..");
    @ArchTest static final ArchRule web_stays_in_infrastructure = noClasses().that().resideOutsideOfPackage("..infrastructure..")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework.web..", "org.springframework.http..");
    @ArchTest static final ArchRule controllers_use_input_ports_only = noClasses().that().haveSimpleNameEndingWith("Controller")
            .and().resideInAPackage("..infrastructure.adapter.in.rest..")
            .should().dependOnClassesThat().resideInAnyPackage("..application.service..", "..application.port.out..", "..infrastructure.adapter.out..");
}
````

### Pruebas: com.example.reservations.infrastructure.adapter.in.rest

#### Modificado: `src/test/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationControllerTest.java`

````java
package com.example.reservations.infrastructure.adapter.in.rest;
import com.example.reservations.application.port.in.*;
import com.example.reservations.domain.exception.*;
import com.example.reservations.domain.model.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.util.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(ReservationController.class)
@Import({ReservationHttpMapper.class, ReservationEtags.class,
        com.example.reservations.infrastructure.config.RestJsonConfiguration.class})
class ReservationControllerTest {
    @Test void conditionalGetStillReadsOriginAndNeverAuthorizesStorage() throws Exception {
        when(reservations.find(1L)).thenReturn(persisted(), persisted(), persisted().cancelar());
        mvc.perform(get("/api/v1/reservas/1").header("If-None-Match", "W/" + tag(persisted())))
                .andExpect(status().isNotModified()).andExpect(content().string(""))
                .andExpect(header().string("Cache-Control", "no-store")).andExpect(header().string("ETag", tag(persisted())));
        mvc.perform(get("/api/v1/reservas/1").header("If-None-Match", "\"other\", " + tag(persisted())))
                .andExpect(status().isNotModified());
        mvc.perform(get("/api/v1/reservas/1").header("If-None-Match", tag(persisted())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CANCELADA"));
        verify(reservations, times(3)).find(1L);
    }
    @Test void conditionalListSupports304ButNeverCachesPassengers() throws Exception {
        when(listing.list(any())).thenReturn(new ReservationPage(List.of(persisted()), null));
        var response = mvc.perform(get("/api/v1/reservas")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store")).andReturn();
        mvc.perform(get("/api/v1/reservas").header("If-None-Match", response.getResponse().getHeader("ETag")))
                .andExpect(status().isNotModified()).andExpect(content().string(""))
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(listing, times(2)).list(any());
    }
    @Test void wildcardRequiresAnExistingResource() throws Exception {
        when(reservations.find(1L)).thenReturn(persisted());
        mvc.perform(get("/api/v1/reservas/1").header("If-None-Match", "*")).andExpect(status().isNotModified());
        when(reservations.find(2L)).thenThrow(new ReservationNotFoundException(2L));
        mvc.perform(get("/api/v1/reservas/2").header("If-None-Match", "*")).andExpect(status().isNotFound());
    }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired ReservationEtags etags;
    @Autowired ReservationHttpMapper mapper;
    @MockitoBean ReservationUseCases reservations;
    @MockitoBean ListReservationsUseCase listing;
    final String body = "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}";
    final String modifyBody = "{\"itinerarioId\":\"1\",\"pasajeroIds\":[\"2\"]}";
    String tag(Reserva r) { return etags.of(mapper.toResponse(r)); }
    @Test void createsDtoWithLocationAndEtagAndPassesClientKey() throws Exception {
        when(reservations.create(datos(), "client-key")).thenReturn(persisted());
        mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "client-key")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(header().string("Location", "/api/v1/reservas/1"))
                .andExpect(header().string("ETag", tag(persisted())))
                .andExpect(jsonPath("$.id").value("1"))
                .andExpect(jsonPath("$.itinerario.precio.importe").value("100.00"))
                .andExpect(jsonPath("$.itinerario.segmentos[0].fechaVuelo").value("2031-01-01T10:00:00Z"))
                .andExpect(jsonPath("$.version").doesNotExist()).andExpect(jsonPath("$.idempotencyKey").doesNotExist());
        verify(reservations).create(datos(), "client-key");
    }
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"usuarioId\":null,\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}",
            "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[]}",
            "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\",\"1\"]}",
            "{\"usuarioId\":\" \",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}",
            "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[null]}",
            "{\"usuarioId\":1,\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}",
            "{\"usuarioId\":true,\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}",
            "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[1.5]}",
            "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"],\"extra\":true}", "{"})
    void invalidBodiesNeverReachPorts(String invalid) throws Exception {
        mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400)).andExpect(jsonPath("$.codigo").value("SOLICITUD_INVALIDA"))
                .andExpect(jsonPath("$.instance").value("/api/v1/reservas"));
        verifyNoInteractions(reservations, listing);
    }
    @Test void keyIsRequiredAndValidatedBeforePort() throws Exception {
        mvc.perform(post("/api/v1/reservas").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        for (String key : List.of("", "bad key", "a".repeat(101))) {
            mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", key).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(reservations, listing);
    }
    @Test void duplicateKeyIs409WithoutLeakingExceptionDetails() throws Exception {
        when(reservations.create(any(), anyString())).thenThrow(new DuplicateReservationException());
        mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("CLAVE_IDEMPOTENCIA_UTILIZADA"));
    }
    @Test void getsDtoAndNotFoundAsProblem() throws Exception {
        when(reservations.find(1L)).thenReturn(persisted());
        mvc.perform(get("/api/v1/reservas/1")).andExpect(status().isOk())
                .andExpect(header().string("ETag", tag(persisted()))).andExpect(jsonPath("$.estado").value("ACTIVA"));
        when(reservations.find(2L)).thenThrow(new ReservationNotFoundException(2L));
        mvc.perform(get("/api/v1/reservas/2")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.codigo").value("RECURSO_NO_ENCONTRADO"));
    }
    @Test void listsWithDefaultsAndFilters() throws Exception {
        when(listing.list(new ReservationQuery(null, null, 20, null))).thenReturn(new ReservationPage(List.of(), null));
        mvc.perform(get("/api/v1/reservas")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.siguienteCursor").value(org.hamcrest.Matchers.nullValue()));
        when(listing.list(new ReservationQuery(1L, Reserva.Estado.ACTIVA, 5, "abc")))
                .thenReturn(new ReservationPage(List.of(persisted()), "next"));
        mvc.perform(get("/api/v1/reservas").param("usuarioId", "1").param("estado", "ACTIVA").param("limite", "5").param("cursor", "abc"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.siguienteCursor").value("next"));
    }
    @Test void rejectsInvalidQueryAndIdsBeforePorts() throws Exception {
        for (String limit : List.of("0", "101", "bad")) {
            mvc.perform(get("/api/v1/reservas").param("limite", limit)).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/v1/reservas").param("estado", "CONFIRMADA")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/reservas").param("cursor", "")).andExpect(status().isBadRequest());
        for (String id : List.of("0", "-1", "999999999999999999999999", "abc", "01")) {
            mvc.perform(get("/api/v1/reservas/" + id)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(reservations, listing);
    }
    @Test void translatesIfMatchIntoExpectedVersionAndPreservesOwner() throws Exception {
        Reserva changed = persisted().modificar(usuario(), itinerario(), List.of(pasajero(2)));
        when(reservations.find(1L)).thenReturn(persisted());
        when(reservations.modify(1L, 0, new DatosReserva(1L, 1L, Set.of(2L)))).thenReturn(changed);
        mvc.perform(put("/api/v1/reservas/1").header("If-Match", tag(persisted())).contentType(MediaType.APPLICATION_JSON).content(modifyBody))
                .andExpect(status().isOk()).andExpect(header().string("ETag", tag(changed))).andExpect(jsonPath("$.revision").value("1"));
        verify(reservations).modify(1L, 0, new DatosReserva(1L, 1L, Set.of(2L)));
    }
    @Test void staleTagAndAtomicRaceBothReturn409() throws Exception {
        when(reservations.find(1L)).thenReturn(persisted());
        mvc.perform(put("/api/v1/reservas/1").header("If-Match", tag(persisted().cancelar())).contentType(MediaType.APPLICATION_JSON).content(modifyBody))
                .andExpect(status().isConflict());
        verify(reservations, never()).modify(anyLong(), anyLong(), any());
        when(reservations.modify(anyLong(), anyLong(), any())).thenThrow(new VersionConflictException());
        mvc.perform(put("/api/v1/reservas/1").header("If-Match", tag(persisted())).contentType(MediaType.APPLICATION_JSON).content(modifyBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("REVISION_DESACTUALIZADA"));
    }
    @Test void missingWeakWildcardAndMultipleEtagsAreRejectedBeforeUseCases() throws Exception {
        mvc.perform(delete("/api/v1/reservas/1")).andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/reservas/1").contentType(MediaType.APPLICATION_JSON).content(modifyBody)).andExpect(status().isBadRequest());
        for (String value : List.of("*", "W/" + tag(persisted()), "invalid", tag(persisted()) + "," + tag(persisted()))) {
            mvc.perform(delete("/api/v1/reservas/1").header("If-Match", value)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(reservations, listing);
    }
    @Test void cancelReturnsCancelledDtoAndNewEtag() throws Exception {
        when(reservations.find(1L)).thenReturn(persisted());
        when(reservations.cancel(1L, 0)).thenReturn(persisted().cancelar());
        mvc.perform(delete("/api/v1/reservas/1").header("If-Match", tag(persisted())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("CANCELADA"))
                .andExpect(header().string("ETag", tag(persisted().cancelar())));
        verify(reservations).cancel(1L, 0);
    }
    @Test void mapsActualCoreExceptionTypesAndSanitizesUnexpectedFailures() throws Exception {
        for (RuntimeException failure : List.of(new DomainException("internal detail"),
                new UnknownAirportException("secret"), new ReferenceNotFoundException("usuario", 9L))) {
            doThrow(failure).when(reservations).create(any(), anyString());
            mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        doThrow(new ReferenceNotFoundException("pasajeros", 9L)).when(reservations).create(any(), anyString());
        mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "key").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound());
        when(reservations.find(1L)).thenReturn(persisted());
        when(reservations.modify(anyLong(), anyLong(), any())).thenThrow(new ReservationNotModifiableException());
        mvc.perform(put("/api/v1/reservas/1").header("If-Match", tag(persisted())).contentType(MediaType.APPLICATION_JSON).content(modifyBody))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("RESERVA_CANCELADA"));
        doThrow(new RuntimeException("SELECT password FROM secret_table")).when(reservations).find(1L);
        var result = mvc.perform(get("/api/v1/reservas/1")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.codigo").value("ERROR_INTERNO")).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("password", "secret_table", "stackTrace");
    }
    @Test void protocolErrorsAlsoUseProblemDetail() throws Exception {
        mvc.perform(post("/api/v1/reservas").contentType(MediaType.TEXT_PLAIN).content("bad"))
                .andExpect(status().isUnsupportedMediaType()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(patch("/api/v1/reservas/1")).andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405));
        mvc.perform(get("/api/v1/no-existe")).andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }
    @Test void etagCoversSharedDataAndResourceIdentityNotOnlyVersion() {
        Reserva base = persisted();
        Reserva other = new Reserva(2L, base.usuario(), base.itinerario(), base.pasajeros(), "other", base.estado(), 0);
        Itinerario priceChanged = new Itinerario(base.itinerario().id(), new java.math.BigDecimal("101.00"), "PEN", base.itinerario().segmentos());
        Reserva reprChanged = new Reserva(1L, base.usuario(), priceChanged, base.pasajeros(), "key", base.estado(), 0);
        assertThat(tag(base)).isNotEqualTo(tag(other)).isNotEqualTo(tag(reprChanged));
    }
}
````

#### Modificado: `src/test/java/com/example/reservations/infrastructure/adapter/in/rest/ExternalCityValidationTest.java`

````java
package com.example.reservations.infrastructure.adapter.in.rest;

import com.example.reservations.application.port.in.ListReservationsUseCase;
import com.example.reservations.application.port.out.*;
import com.example.reservations.application.service.ReservationService;
import com.example.reservations.infrastructure.adapter.out.airport.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;
import java.time.*;
import java.util.*;
import static com.example.reservations.TestFixtures.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** POST -> controller -> caso de uso real -> cliente REST simulado; ninguna API externa real. */
class ExternalCityValidationTest {
    MockRestServiceServer server;
    MockMvc mvc;
    ReservationStore store;
    com.example.reservations.infrastructure.adapter.out.cache.MemoryAirportExistenceCache cache;
    @BeforeEach void setup() {
        var builder = RestClient.builder().baseUrl("https://provider.example");
        server = MockRestServiceServer.bindTo(builder).build();
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        cache = new com.example.reservations.infrastructure.adapter.out.cache.MemoryAirportExistenceCache(clock, Duration.ofMinutes(5), Duration.ofSeconds(30), 10);
        var airports = new CachingAirportCatalog(new BoundedRemoteAirportCatalog(new RestCityLookupClient(builder.build(), "/cities"), 2), cache);
        store = mock(ReservationStore.class);
        BookingCatalog catalog = mock(BookingCatalog.class);
        when(catalog.findUsuario(1L)).thenReturn(Optional.of(usuario()));
        when(catalog.findItinerario(1L)).thenReturn(Optional.of(itinerario()));
        when(catalog.findPasajeros(Set.of(1L))).thenReturn(List.of(pasajero(1)));
        var service = new ReservationService(store, catalog, airports, clock);
        var mapper = new ReservationHttpMapper();
        var json = new ObjectMapper().findAndRegisterModules();
        var controller = new ReservationController(service, mock(ListReservationsUseCase.class), mapper, new ReservationEtags(json));
        mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new ReservationExceptionHandler()).build();
    }
    @AfterEach void verifyRequests() { server.verify(); }
    org.springframework.test.web.servlet.ResultActions create() throws Exception {
        return mvc.perform(post("/api/v1/reservas").header("Idempotency-Key", "client-key")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}"));
    }
    @Test void postChecksBothCitiesOnMissAndEmpty200MeansCityDoesNotExist() throws Exception {
        server.expect(requestTo("https://provider.example/cities?airportCode=LIM"))
                .andRespond(withSuccess("{\"cities\":[{\"airportCode\":\"LIM\",\"name\":\"Lima\"}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://provider.example/cities?airportCode=CUZ"))
                .andRespond(withSuccess("{\"cities\":[]}", MediaType.APPLICATION_JSON));
        create().andExpect(status().isBadRequest()).andExpect(jsonPath("$.codigo").value("SOLICITUD_INVALIDA"));
        verifyNoInteractions(store);
    }
    @Test void failureWithoutCacheIs503AndNeverPersistsAnUnvalidatedReservation() throws Exception {
        server.expect(anything()).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE).body("private diagnostic"));
        create().andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.codigo").value("CATALOGO_NO_DISPONIBLE"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        verifyNoInteractions(store);
    }
    @Test void validCacheHitsAllowPostWithoutCallingEitherRemoteLookup() throws Exception {
        cache.put("LIM", true); cache.put("CUZ", true);
        when(store.saveWithEvent(any(), eq(-1L), any())).thenReturn(persisted());
        create().andExpect(status().isCreated());
        verify(store).saveWithEvent(any(), eq(-1L), any());
    }
    @Test void upstream401OnMissDoesNotBecomeAUserError() throws Exception {
        server.expect(anything()).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        create().andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.codigo").value("CATALOGO_NO_DISPONIBLE"));
        verifyNoInteractions(store);
    }
}
````

### Pruebas: com.example.reservations.infrastructure.adapter.out.airport

#### Nuevo: `src/test/java/com/example/reservations/infrastructure/adapter/out/airport/CachingAirportCatalogTest.java`

````java
package com.example.reservations.infrastructure.adapter.out.airport;
import com.example.reservations.application.port.out.AirportCatalog;
import com.example.reservations.infrastructure.adapter.out.cache.*;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CachingAirportCatalogTest {
    Clock clock = mock(Clock.class);
    Instant now = Instant.parse("2026-11-02T00:00:00Z");
    MemoryAirportExistenceCache memory() {
        when(clock.instant()).thenReturn(now);
        return new MemoryAirportExistenceCache(clock, Duration.ofMinutes(5), Duration.ofSeconds(30), 2);
    }
    @Test void hitsSkipOriginAndNegativeEntriesExpireSooner() {
        var origin = mock(AirportCatalog.class);
        when(origin.exists("LIM")).thenReturn(true);
        when(origin.exists("CUZ")).thenReturn(false, true);
        var cache = new CachingAirportCatalog(origin, memory());
        assertThat(cache.exists("LIM")).isTrue(); assertThat(cache.exists("LIM")).isTrue();
        assertThat(cache.exists("CUZ")).isFalse(); assertThat(cache.exists("CUZ")).isFalse();
        verify(origin, times(1)).exists("LIM"); verify(origin, times(1)).exists("CUZ");
        when(clock.instant()).thenReturn(now.plusSeconds(30));
        assertThat(cache.exists("CUZ")).isTrue(); verify(origin, times(2)).exists("CUZ");
        assertThat(cache.exists("LIM")).isTrue(); verify(origin, times(1)).exists("LIM");
        when(clock.instant()).thenReturn(now.plusSeconds(300));
        assertThat(cache.exists("LIM")).isTrue(); verify(origin, times(2)).exists("LIM");
    }
    @Test void activeInvalidationDeletesTheCodeAndLoadsChangedOrigin() {
        var origin = mock(AirportCatalog.class);
        when(origin.exists("LIM")).thenReturn(true, false);
        var storage = memory();
        var cache = new CachingAirportCatalog(origin, storage);
        assertThat(cache.exists("LIM")).isTrue(); cache.invalidate("LIM");
        assertThat(storage.get("LIM")).isEmpty();
        assertThat(cache.exists("LIM")).isFalse();
    }
    @Test void lruCapacityMetricsAndExpiryAreObservableWithoutSensitiveValues() {
        var storage = memory();
        var metrics = new SimpleMeterRegistry();
        var cache = new ResilientAirportExistenceCache(storage, metrics, "memory");
        assertThat(cache.get("LIM")).isEmpty();
        cache.put("LIM", true); cache.put("CUZ", false); cache.get("LIM"); cache.put("AQP", true);
        assertThat(cache.get("CUZ")).isEmpty();
        assertThat(metrics.get("reservations.cache.hits").counter().count()).isEqualTo(1);
        assertThat(metrics.get("reservations.cache.misses").counter().count()).isEqualTo(2);
        assertThat(metrics.get("reservations.cache.size").gauge().value()).isEqualTo(2);
        assertThat(metrics.get("reservations.cache.evictions").functionCounter().count()).isEqualTo(1);
        cache.invalidate("LIM");
        assertThat(metrics.get("reservations.cache.invalidations").counter().count()).isEqualTo(1);
        assertThatIllegalArgumentException().isThrownBy(() -> cache.put("passenger@example.com", true));
        when(clock.instant()).thenReturn(now.plusSeconds(300));
        assertThat(cache.size()).isZero();
        assertThat(cache.evictions()).isEqualTo(2);
    }
    @Test void redisReadAndWriteFailuresDegradeToOriginWithoutCachingErrors() {
        var broken = mock(AirportExistenceCache.class);
        when(broken.get("LIM")).thenThrow(new IllegalStateException("Redis offline"));
        doThrow(new IllegalStateException("Redis offline")).when(broken).put("LIM", true);
        var metrics = new SimpleMeterRegistry();
        var origin = mock(AirportCatalog.class); when(origin.exists("LIM")).thenReturn(true);
        var catalog = new CachingAirportCatalog(origin, new ResilientAirportExistenceCache(broken, metrics, "redis"));
        assertThat(catalog.exists("LIM")).isTrue(); assertThat(catalog.exists("LIM")).isTrue();
        verify(origin, times(2)).exists("LIM");
        assertThat(metrics.get("reservations.cache.errors").counter().count()).isPositive();
        var storage = memory();
        var failure = new IllegalStateException("provider down");
        var failing = new CachingAirportCatalog(code -> { throw failure; }, storage);
        assertThatThrownBy(() -> failing.exists("LIM")).isSameAs(failure);
        assertThat(storage.get("LIM")).isEmpty();
    }
    @Test void concurrentMissesShareOneLoadAndInvalidationPreventsLateRepopulation() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var storage = memory();
        var catalog = new CachingAirportCatalog(code -> {
            calls.incrementAndGet(); entered.countDown();
            try { if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("test stalled"); }
            catch (InterruptedException ex) { throw new AssertionError(ex); }
            return true;
        }, storage);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> catalog.exists("LIM"));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                catalog.invalidate("LIM");
            } finally { release.countDown(); }
            assertThat(first.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(storage.get("LIM")).isEmpty();
            var a = executor.submit(() -> catalog.exists("LIM"));
            var b = executor.submit(() -> catalog.exists("LIM"));
            assertThat(a.get(5, TimeUnit.SECONDS)).isTrue(); assertThat(b.get(5, TimeUnit.SECONDS)).isTrue();
            assertThat(calls.get()).isEqualTo(2);
        }
    }
    @Test void aSecondConcurrentMissWaitsForTheSameRemoteRequest() throws Exception {
        var entered = new CountDownLatch(1); var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var cache = new CachingAirportCatalog(code -> {
            calls.incrementAndGet(); entered.countDown();
            try { if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("test stalled"); }
            catch (InterruptedException ex) { throw new AssertionError(ex); }
            return true;
        }, memory());
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> cache.exists("LIM"));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                var second = executor.submit(() -> cache.exists("LIM"));
                try {
                    assertThatThrownBy(() -> second.get(50, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                    assertThat(calls.get()).isEqualTo(1);
                } finally { release.countDown(); }
                assertThat(second.get(5, TimeUnit.SECONDS)).isTrue();
            } finally { release.countDown(); }
            assertThat(first.get(5, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(calls.get()).isEqualTo(1);
    }
}
````

### Pruebas: com.example.reservations.infrastructure.adapter.out.cache

#### Nuevo: `src/test/java/com/example/reservations/infrastructure/adapter/out/cache/RedisAirportCacheIT.java`

````java
package com.example.reservations.infrastructure.adapter.out.cache;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import java.time.Duration;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RedisAirportCacheIT {
    GenericContainer<?> container;
    LettuceConnectionFactory factory;
    StringRedisTemplate redis;
    String namespace;
    @BeforeAll void start() {
        String configured = System.getenv("TEST_REDIS_PORT");
        String host = "127.0.0.1";
        int port;
        if (configured == null) {
            container = new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine")).withExposedPorts(6379);
            container.start(); host = container.getHost(); port = container.getMappedPort(6379);
        } else port = Integer.parseInt(configured);
        factory = new LettuceConnectionFactory(host, port); factory.afterPropertiesSet();
        redis = new StringRedisTemplate(factory);
    }
    @BeforeEach void prefix() { namespace = "cache-test-" + UUID.randomUUID(); }
    @AfterEach void cleanup() { redis.delete(List.of("{" + namespace + "}:values", "{" + namespace + "}:expiry")); }
    @AfterAll void close() { if (factory != null) factory.destroy(); if (container != null) container.stop(); }
    RedisAirportExistenceCache cache(Duration positive, Duration negative, int capacity) {
        return new RedisAirportExistenceCache(redis, namespace, positive, negative, capacity);
    }
    @Test void entriesAreSharedBoundedAndContainOnlyCodesAndBooleans() {
        var first = cache(Duration.ofSeconds(30), Duration.ofSeconds(5), 2);
        var second = cache(Duration.ofSeconds(30), Duration.ofSeconds(5), 2);
        first.put("LIM", true); first.put("CUZ", false);
        assertThat(second.get("LIM")).contains(true); assertThat(second.get("CUZ")).contains(false);
        first.put("AQP", true);
        assertThat(second.get("CUZ")).isEmpty();
        assertThat(second.size()).isEqualTo(2);
        Map<Object, Object> stored = redis.opsForHash().entries("{" + namespace + "}:values");
        assertThat(stored).containsOnly(entry("LIM", "1"), entry("AQP", "1"));
        second.invalidate("LIM");
        assertThat(first.get("LIM")).isEmpty();
        assertThat(first.evictions()).isEqualTo(1);
    }
    @Test void negativeTtlExpiresWithoutExtendingPositiveTtl() {
        var cache = cache(Duration.ofSeconds(5), Duration.ofMillis(100), 2);
        cache.put("LIM", true); cache.put("CUZ", false);
        await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(cache.get("CUZ")).isEmpty());
        assertThat(cache.get("LIM")).contains(true);
        assertThat(cache.evictions()).isEqualTo(1);
    }
    @Test void partialRedisEvictionNeverServesAnEntryWithoutExpiryMetadata() {
        var cache = cache(Duration.ofSeconds(5), Duration.ofSeconds(1), 2);
        cache.put("LIM", true);
        redis.delete("{" + namespace + "}:expiry");
        assertThat(cache.get("LIM")).isEmpty();
        assertThat(cache.size()).isZero();
    }
}
````

### Pruebas: com.example.reservations.infrastructure.adapter.out.persistence

#### Modificado: `src/test/java/com/example/reservations/infrastructure/adapter/out/persistence/PostgresPersistenceIT.java`

````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import com.example.reservations.domain.exception.*;
import com.example.reservations.application.port.in.ReservationUseCases;
import com.example.reservations.application.port.out.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import java.util.*;
import java.util.concurrent.*;
import static com.example.reservations.TestFixtures.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"reservations.airports=LIM,CUZ,AQP", "spring.jpa.properties.hibernate.generate_statistics=true",
                "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=OFF"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PostgresPersistenceIT {
    private static final String SCHEMA = "test_bookings_" + UUID.randomUUID().toString().replace("-", "");
    private static PostgreSQLContainer<?> postgres;
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("TEST_DATABASE_URL");
        String user = System.getenv().getOrDefault("TEST_DATABASE_USER", "reservations");
        String password = System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "reservations_dev");
        if (url == null || url.isBlank()) {
            postgres = new PostgreSQLContainer<>("postgres:18-alpine").withDatabaseName("reservations_test");
            postgres.start();
            url = postgres.getJdbcUrl(); user = postgres.getUsername(); password = postgres.getPassword();
        }
        final String jdbcUrl = url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
        final String username = user, secret = password;
        registry.add("spring.datasource.url", () -> jdbcUrl);
        registry.add("spring.datasource.username", () -> username);
        registry.add("spring.datasource.password", () -> secret);
        registry.add("spring.flyway.schemas", () -> SCHEMA);
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired ReservationStore store;
    @Autowired BookingCatalog catalog;
    @Autowired ReservationUseCases service;
    @Autowired ObjectMapper json;
    @Autowired EntityManagerFactory emf;
    @Autowired EntityManager em;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired org.springframework.boot.test.web.client.TestRestTemplate http;

    private org.springframework.http.ResponseEntity<String> request(org.springframework.http.HttpMethod method,
            String path, String body, String header, String value) {
        var headers = new org.springframework.http.HttpHeaders();
        if (body != null) headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        if (header != null) headers.set(header, value);
        return http.exchange(path, method, new org.springframework.http.HttpEntity<>(body, headers), String.class);
    }
    private org.springframework.http.ResponseEntity<String> post(String key) {
        return request(org.springframework.http.HttpMethod.POST, "/api/v1/reservas",
                "{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}", "Idempotency-Key", key);
    }

    @Test void completeHttpFlowPersistsChangesAndUsesConditionalWrites() throws Exception {
        var created = post("http-flow");
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        String location = created.getHeaders().getLocation().toString();
        String firstTag = created.getHeaders().getETag();
        assertThat(request(org.springframework.http.HttpMethod.GET, location, null, "If-None-Match", firstTag)
                .getStatusCode().value()).isEqualTo(304);
        var found = http.getForEntity(location, String.class);
        assertThat(found.getHeaders().getETag()).isEqualTo(firstTag);
        assertThat(json.readTree(found.getBody()).path("itinerario").path("segmentos").get(0).path("fechaVuelo").asText())
                .isEqualTo("2099-01-01T10:00:00Z");
        var changed = request(org.springframework.http.HttpMethod.PUT, location,
                "{\"itinerarioId\":\"2\",\"pasajeroIds\":[\"1\",\"2\"]}", "If-Match", firstTag);
        assertThat(changed.getStatusCode().value()).isEqualTo(200);
        var fresh = request(org.springframework.http.HttpMethod.GET, location, null, "If-None-Match", firstTag);
        assertThat(fresh.getStatusCode().value()).isEqualTo(200);
        assertThat(fresh.getHeaders().getETag()).isEqualTo(changed.getHeaders().getETag());
        assertThat(fresh.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(json.readTree(changed.getBody()).path("revision").asLong()).isEqualTo(1);
        assertThat(request(org.springframework.http.HttpMethod.DELETE, location, null, "If-Match", firstTag)
                .getStatusCode().value()).isEqualTo(409);
        var cancelled = request(org.springframework.http.HttpMethod.DELETE, location, null, "If-Match", changed.getHeaders().getETag());
        assertThat(cancelled.getStatusCode().value()).isEqualTo(200);
        assertThat(json.readTree(cancelled.getBody()).path("estado").asText()).isEqualTo("CANCELADA");
        assertThat(request(org.springframework.http.HttpMethod.DELETE, location, null, "If-Match", cancelled.getHeaders().getETag())
                .getHeaders().getETag()).isEqualTo(cancelled.getHeaders().getETag());
        assertThat(request(org.springframework.http.HttpMethod.PUT, location,
                "{\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}", "If-Match", cancelled.getHeaders().getETag())
                .getStatusCode().value()).isEqualTo(409);
        assertThat(post("http-flow").getStatusCode().value()).isEqualTo(409);
        assertThat(count("reserva")).isEqualTo(1);
        assertThat(count("reservation_outbox")).isEqualTo(3);
    }

    @Test void httpListingPaginatesWithoutDuplicatesAndRejectsChangedFilters() throws Exception {
        post("page-1"); post("page-2"); post("page-3");
        var first = json.readTree(http.getForObject("/api/v1/reservas?usuarioId=1&limite=2", String.class));
        assertThat(first.path("items").size()).isEqualTo(2);
        String cursor = first.path("siguienteCursor").asText();
        var second = json.readTree(http.getForObject("/api/v1/reservas?usuarioId=1&limite=2&cursor={cursor}", String.class, cursor));
        assertThat(second.path("items").size()).isEqualTo(1);
        assertThat(second.path("items").get(0).path("id").asText()).isEqualTo("3");
        assertThat(second.path("siguienteCursor").isNull()).isTrue();
        assertThat(http.getForEntity("/api/v1/reservas?usuarioId=1&limite=1&cursor={cursor}", String.class, cursor)
                .getStatusCode().value()).isEqualTo(400);
        var empty = json.readTree(http.getForObject("/api/v1/reservas?estado=CANCELADA", String.class));
        assertThat(empty.path("items").isEmpty()).isTrue();
    }

    @Test void concurrentHttpCreatesAndUpdatesReturnOneConflict() throws Exception {
        try (var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<Integer> work = () -> { start.await(); return post("http-race").getStatusCode().value(); };
            var a = executor.submit(work); var b = executor.submit(work); start.countDown();
            assertThat(List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS))).containsExactlyInAnyOrder(201, 409);
            assertThat(count("reserva")).isEqualTo(1);
            long id = jdbc.queryForObject("SELECT id FROM reserva", Long.class);
            String path = "/api/v1/reservas/" + id;
            String tag = http.getForEntity(path, String.class).getHeaders().getETag();
            var gate = new CountDownLatch(1);
            var update = executor.submit(() -> { gate.await(); return request(org.springframework.http.HttpMethod.PUT, path,
                    "{\"itinerarioId\":\"2\",\"pasajeroIds\":[\"2\"]}", "If-Match", tag).getStatusCode().value(); });
            var cancel = executor.submit(() -> { gate.await(); return request(org.springframework.http.HttpMethod.DELETE, path,
                    null, "If-Match", tag).getStatusCode().value(); });
            gate.countDown();
            assertThat(List.of(update.get(20, TimeUnit.SECONDS), cancel.get(20, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
            assertThat(count("reservation_outbox")).isEqualTo(2);
            assertThat(service.find(id).version()).isEqualTo(1);
        }
    }

    @Test void runtimeOpenApiMatchesVersionedContractAndSwaggerIsAvailable() throws Exception {
        var response = http.getForEntity("/v3/api-docs", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        var actual = json.readTree(response.getBody());
        String yamlText = http.getForObject("/v3/api-docs.yaml", String.class);
        java.nio.file.Files.writeString(java.nio.file.Path.of("target/generated-openapi.yaml"), yamlText);
        var yaml = new com.fasterxml.jackson.databind.ObjectMapper(new com.fasterxml.jackson.dataformat.yaml.YAMLFactory());
        try (var contract = getClass().getResourceAsStream("/contracts/openapi.yaml")) {
            assertThat(contract).isNotNull();
            assertThat(actual).isEqualTo(yaml.readTree(contract));
        }
        assertThat(yaml.readTree(yamlText)).isEqualTo(actual);
        assertThat(actual.path("openapi").asText()).isEqualTo("3.0.3");
        assertThat(actual.path("paths").size()).isEqualTo(2);
        assertThat(actual.path("paths").path("/reservas").path("post").path("operationId").asText()).isEqualTo("crearReserva");
        assertThat(actual.path("components").path("schemas").path("ActualizarReservaRequest").path("properties").has("revisionEsperada")).isFalse();
        assertThat(http.getForEntity("/swagger-ui/index.html", String.class).getStatusCode().value()).isEqualTo(200);
    }

    @BeforeEach void seed() {
        // Sólo se modifica el esquema aleatorio creado por esta suite, nunca el esquema público.
        jdbc.execute("TRUNCATE reservation_outbox, reserva_pasajero, reserva, itinerario_segmento, itinerario, segmento, pasajero, usuario RESTART IDENTITY CASCADE");
        jdbc.execute("INSERT INTO usuario DEFAULT VALUES");
        jdbc.execute("INSERT INTO pasajero(nombre,apellido,fecha_nacimiento) VALUES ('Ana','Pérez','1990-01-01'),('Luis','Díaz','1988-02-02')");
        jdbc.execute("INSERT INTO segmento(origen,destino,aerolinea,fecha) VALUES ('LIM','CUZ','LATAM','2099-01-01 10:00'),('CUZ','AQP','LATAM','2099-01-01 14:00')");
        jdbc.execute("INSERT INTO itinerario(precio,moneda) VALUES (100.00,'PEN'),(200.00,'USD')");
        jdbc.execute("INSERT INTO itinerario_segmento(itinerario_id,segmento_id,orden) VALUES (1,2,2),(1,1,1),(2,1,1)");
    }
    @AfterAll void cleanup() {
        // SCHEMA siempre se genera internamente con [a-z0-9_]; ningún nombre viene del entorno.
        jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
        if (postgres != null) postgres.stop();
    }
    Reserva create(String key) { return service.create(new DatosReserva(1L, 1L, Set.of(1L)), key); }
    long count(String table) { return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class); }

    @Test void migrationsAndHibernateValidationStartTheApplication() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IN ('1','2')", Long.class)).isEqualTo(2);
        assertThat(service).isNotNull();
    }
    @Test void cacheMetricsAreExposedWithoutPersonalDataOrRedisDependency() throws Exception {
        var response = http.getForEntity("/actuator/metrics/reservations.cache.hits", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        var metric = json.readTree(response.getBody());
        assertThat(metric.path("name").asText()).isEqualTo("reservations.cache.hits");
        assertThat(response.getBody()).doesNotContain("pasajero", "usuarioId", "fechaNacimiento");
        assertThat(http.getForEntity("/actuator/health", String.class).getStatusCode().value()).isEqualTo(200);
    }
    @Test void createsRoundTripsSharedReferencesAndAtomicOutbox() throws Exception {
        Reserva saved = create("create");
        assertThat(saved.id()).isPositive();
        assertThat(saved.version()).isZero();
        assertThat(store.findById(saved.id())).contains(saved);
        assertThat(saved.itinerario().segmentos()).extracting(ItinerarioSegmento::orden).containsExactly(1, 2);
        assertThat(catalog.findItinerario(2L).orElseThrow().segmentos().getFirst().segmento())
                .isEqualTo(saved.itinerario().segmentos().getFirst().segmento());
        assertThat(count("segmento")).isEqualTo(2);
        assertThat(count("pasajero")).isEqualTo(2);
        assertThat(count("reservation_outbox")).isEqualTo(1);
        String payload = jdbc.queryForObject("SELECT payload::text FROM reservation_outbox", String.class);
        ReservationEvent event = json.readValue(payload, ReservationEvent.class);
        assertThat(event.reservation()).isEqualTo(saved);
        assertThat(event.type()).isEqualTo(ReservationEvent.Type.CREATED);
    }
    @Test void timestampWithoutZonePreservesClockTimeOnReadAndWrite() {
        assertThat(catalog.findItinerario(1L).orElseThrow().segmentos().getFirst().segmento().fecha())
                .isEqualTo(java.time.LocalDateTime.of(2099, 1, 1, 10, 0));
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            SegmentoJpa entity = new SegmentoJpa();
            entity.origen = "AQP"; entity.destino = "LIM"; entity.aerolinea = "LATAM";
            entity.fecha = java.time.LocalDateTime.of(2099, 2, 1, 17, 30);
            em.persist(entity);
            em.flush();
        });
        assertThat(jdbc.queryForObject("SELECT to_char(fecha, 'YYYY-MM-DD HH24:MI') FROM segmento WHERE origen='AQP'", String.class))
                .isEqualTo("2099-02-01 17:30");
    }
    @Test void passengerOnlyModificationIncrementsRootVersionExactlyOnce() {
        Reserva saved = create("modify");
        Reserva changed = service.modify(saved.id(), 0, new DatosReserva(1L, 1L, Set.of(1L, 2L)));
        assertThat(changed.version()).isEqualTo(1);
        assertThat(store.findById(saved.id())).contains(changed);
        assertThat(count("reserva_pasajero")).isEqualTo(2);
        assertThat(count("pasajero")).isEqualTo(2);
        assertThat(count("reservation_outbox")).isEqualTo(2);
        assertThat(service.modify(saved.id(), 1, new DatosReserva(1L, 1L, Set.of(1L, 2L)))).isEqualTo(changed);
        assertThat(count("reservation_outbox")).isEqualTo(2);
    }
    @Test void changesItineraryWithoutDeletingSharedSegmentsAndCancelsIdempotently() {
        Reserva saved = create("itinerary");
        Reserva changed = service.modify(saved.id(), 0, new DatosReserva(1L, 2L, Set.of(2L)));
        assertThat(changed.itinerario().moneda()).isEqualTo("USD");
        assertThat(changed.version()).isEqualTo(1);
        Reserva cancelled = service.cancel(saved.id(), 1);
        assertThat(service.cancel(saved.id(), 2)).isEqualTo(cancelled);
        assertThat(cancelled.estado()).isEqualTo(Reserva.Estado.CANCELADA);
        assertThat(count("segmento")).isEqualTo(2);
        assertThat(count("itinerario_segmento")).isEqualTo(3);
        assertThat(count("reservation_outbox")).isEqualTo(3);
    }
    @Test void duplicateKeyCannotCreateAnotherReservationButUserCanRepeatItinerary() {
        create("key");
        assertThatThrownBy(() -> create("key")).isInstanceOf(DuplicateReservationException.class);
        create("different-key");
        assertThat(count("reserva")).isEqualTo(2);
        assertThat(count("reservation_outbox")).isEqualTo(2);
    }
    @Test void outboxFailureRollsBackNewReservationAndPassengerLinks() {
        Reserva first = create("first");
        UUID eventId = jdbc.queryForObject("SELECT id FROM reservation_outbox", UUID.class);
        Reserva next = Reserva.crear(first.usuario(), first.itinerario(), first.pasajeros(), "second");
        ReservationEvent duplicate = new ReservationEvent(eventId, ReservationEvent.Type.CREATED, next, NOW);
        assertThatThrownBy(() -> store.saveWithEvent(next, -1, duplicate)).isInstanceOf(PersistenceException.class);
        assertThat(count("reserva")).isEqualTo(1);
        assertThat(count("reserva_pasajero")).isEqualTo(1);
        assertThat(count("reservation_outbox")).isEqualTo(1);
    }
    @Test void outboxFailureAlsoRollsBackUpdatesAndVersion() {
        Reserva first = create("first");
        UUID eventId = jdbc.queryForObject("SELECT id FROM reservation_outbox", UUID.class);
        Reserva next = first.cancelar();
        assertThatThrownBy(() -> store.saveWithEvent(next, 0,
                new ReservationEvent(eventId, ReservationEvent.Type.CANCELLED, next, NOW)))
                .isInstanceOf(PersistenceException.class);
        assertThat(store.findById(first.id())).contains(first);
        assertThat(count("reservation_outbox")).isEqualTo(1);
    }
    @Test void staleWritesDoNotChangeStateOrPublishEvents() {
        Reserva first = create("first");
        service.modify(first.id(), 0, new DatosReserva(1L, 1L, Set.of(2L)));
        Reserva stale = first.cancelar();
        assertThatThrownBy(() -> store.saveWithEvent(stale, 0, event(stale, ReservationEvent.Type.CANCELLED)))
                .isInstanceOf(VersionConflictException.class);
        assertThat(count("reservation_outbox")).isEqualTo(2);
        assertThat(service.find(first.id()).estado()).isEqualTo(Reserva.Estado.ACTIVA);
    }
    @Test void databaseEnforcesJoinKeysOrderChecksAndForeignKeys() {
        for (String sql : List.of(
                "INSERT INTO itinerario_segmento VALUES (1,1,3)",
                "INSERT INTO itinerario_segmento VALUES (2,2,1)",
                "INSERT INTO itinerario_segmento VALUES (2,2,0)",
                "INSERT INTO itinerario_segmento VALUES (2,999,2)",
                "INSERT INTO itinerario(precio,moneda) VALUES (-1,'PEN')",
                "INSERT INTO itinerario(precio,moneda) VALUES (1,'pen')",
                "INSERT INTO segmento(origen,destino,aerolinea,fecha) VALUES ('LIM','LIM','LATAM',now())")) {
            assertThatThrownBy(() -> jdbc.execute(sql)).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        }
        create("links");
        assertThatThrownBy(() -> jdbc.execute("INSERT INTO reserva_pasajero VALUES (1,1)"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
    @Test void concurrentCreatesHaveOneWinner() throws Exception {
        List<Object> results = race(() -> create("same-key"), () -> create("same-key"));
        assertThat(results.stream().filter(Reserva.class::isInstance).count()).isEqualTo(1);
        assertThat(results.stream().filter(DuplicateReservationException.class::isInstance).count()).isEqualTo(1);
        assertThat(count("reserva")).isEqualTo(1);
        assertThat(count("reservation_outbox")).isEqualTo(1);
    }
    @Test void concurrentUpdatesHaveOneWinnerAndOneEvent() throws Exception {
        Reserva first = create("race");
        Reserva cancel = first.cancelar();
        Reserva modify = first.modificar(first.usuario(), first.itinerario(), catalog.findPasajeros(Set.of(2L)));
        List<Object> results = race(
                () -> store.saveWithEvent(cancel, 0, event(cancel, ReservationEvent.Type.CANCELLED)),
                () -> store.saveWithEvent(modify, 0, event(modify, ReservationEvent.Type.MODIFIED)));
        assertThat(results.stream().filter(Reserva.class::isInstance).count()).isEqualTo(1);
        assertThat(results.stream().filter(VersionConflictException.class::isInstance).count()).isEqualTo(1);
        assertThat(service.find(first.id()).version()).isEqualTo(1);
        assertThat(count("reservation_outbox")).isEqualTo(2);
    }
    @Test void singleReservationReadHasBoundedQueriesAndDetachedDomain() {
        Reserva first = create("read");
        var statistics = emf.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();
        Reserva found = store.findById(first.id()).orElseThrow();
        assertThat(found.itinerario().segmentos()).hasSize(2);
        assertThat(found.pasajeros()).hasSize(1);
        assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(6);
    }
    private List<Object> race(Callable<Reserva> a, Callable<Reserva> b) throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Reserva> work : List.of(a, b)) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out");
                    try { return work.call(); } catch (RuntimeException ex) { return ex; }
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            return List.of(futures.get(0).get(20, TimeUnit.SECONDS), futures.get(1).get(20, TimeUnit.SECONDS));
        }
    }
}
````

### Pruebas: com.example.reservations.infrastructure.config

#### Nuevo: `src/test/java/com/example/reservations/infrastructure/config/AirportCacheConfigurationTest.java`

````java
package com.example.reservations.infrastructure.config;
import com.example.reservations.infrastructure.adapter.out.cache.AirportExistenceCache;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import java.time.Clock;
import static org.assertj.core.api.Assertions.*;

class AirportCacheConfigurationTest {
    ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(AirportCacheConfiguration.class)
            .withBean(Clock.class, Clock::systemUTC).withBean(MeterRegistry.class, SimpleMeterRegistry::new);
    @Test void defaultsToMemoryWithoutAnyRedisConnectionFactory() {
        runner.run(c -> {
            assertThat(c).hasNotFailed().doesNotHaveBean(RedisConnectionFactory.class);
            var cache = c.getBean(AirportExistenceCache.class);
            cache.put("LIM", true); assertThat(cache.get("LIM")).contains(true);
        });
    }
    @Test void enabledButUnavailableRedisDoesNotPreventStartupOrPropagateCacheErrors() {
        runner.withPropertyValues("reservations.airport-cache.redis-enabled=true", "spring.data.redis.host=127.0.0.1",
                "spring.data.redis.port=1", "spring.data.redis.connect-timeout=100ms", "spring.data.redis.timeout=100ms")
                .run(c -> {
                    assertThat(c).hasNotFailed();
                    var cache = c.getBean(AirportExistenceCache.class);
                    assertThat(cache.get("LIM")).isEmpty();
                    assertThatCode(() -> cache.put("LIM", true)).doesNotThrowAnyException();
                    assertThatCode(() -> cache.invalidate("LIM")).doesNotThrowAnyException();
                    assertThat(c.getBean(MeterRegistry.class).get("reservations.cache.errors").counter().count()).isEqualTo(3);
                });
    }
    @Test void invalidLimitsCannotCreateAnUnboundedCache() {
        for (String value : new String[]{"capacity=0", "capacity=10001", "positive-ttl=PT0S", "positive-ttl=PT2H",
                "negative-ttl=PT6M", "namespace=bad namespace"}) {
            runner.withPropertyValues("reservations.airport-cache." + value).run(c -> assertThat(c).hasFailed());
        }
    }
}
````

#### Modificado: `src/test/java/com/example/reservations/infrastructure/config/ReservationConfigurationTest.java`

````java
package com.example.reservations.infrastructure.config;
import com.example.reservations.application.port.in.ReservationUseCases;
import com.example.reservations.application.port.out.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import java.time.Clock;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;
class ReservationConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ReservationConfiguration.class)
            .withBean(ReservationStore.class, () -> mock(ReservationStore.class))
            .withBean(ReservationQueryPort.class, () -> mock(ReservationQueryPort.class))
            .withBean(BookingCatalog.class, () -> mock(BookingCatalog.class));
    @Test void wiresServiceAndAnExplicitAirportCatalog() {
        runner.withPropertyValues("reservations.airports= LIM,CUZ, ,LIM").run(context -> {
            assertThat(context).hasSingleBean(ReservationUseCases.class).hasSingleBean(Clock.class);
            assertThat(context.getBean(AirportCatalog.class).exists("LIM")).isTrue();
            assertThat(context.getBean(AirportCatalog.class).exists("CUZ")).isTrue();
            assertThat(context.getBean(AirportCatalog.class).exists("AQP")).isFalse();
        });
    }
    @Test void emptyCatalogFailsClosedAndExternalImplementationCanReplaceIt() {
        runner.run(context -> assertThat(context.getBean(AirportCatalog.class).exists("LIM")).isFalse());
        AirportCatalog external = code -> code.equals("AQP");
        runner.withBean(AirportCatalog.class, () -> external).run(context ->
                assertThat(context.getBean(AirportCatalog.class)).isSameAs(external));
    }
    @Test void enabledProviderWiresRemoteFirstAdapterInsteadOfLocalAllowlist() {
        runner.withPropertyValues("reservations.airport-provider.enabled=true",
                "reservations.airport-provider.base-url=https://provider.example",
                "reservations.airport-provider.auth-value=test-token", "reservations.airports=LIM")
                .run(context -> assertThat(context.getBean(AirportCatalog.class))
                        .isInstanceOf(com.example.reservations.infrastructure.adapter.out.airport.CachingAirportCatalog.class));
    }
}
````
