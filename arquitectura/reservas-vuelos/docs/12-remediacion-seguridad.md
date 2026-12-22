# Etapa 12 — Remediación de seguridad

Entrega: 2026-11-03. Proyecto Maven Java 21 / Spring Boot 3.5.16. Se conservan los paquetes reales `com.example.reservations` y las rutas `/api/v1/reservas`. El documento incluye la matriz, pendientes, comandos y fuentes completas agrupadas por paquete. El ADR 0012 explica las decisiones y la configuración del futuro IdP.

## Matriz de trazabilidad y plan ejecutado

Prioridades: P0 exposición o alteración de datos personales; P1 disponibilidad, atribución y controles operativos; P2 reducción de superficie. “Parcial” identifica dependencias que el código no puede cerrar por sí solo. Las rutas Java de la tabla son relativas a `src/main/java/com/example/reservations`; V3 está en `src/main/resources/db/migration`. Se mantiene la prioridad de severidad e impacto del análisis de amenazas.

| Amenaza | Categoría STRIDE | Mitigación implementada | Archivos afectados | Prioridad |
| --- | --- | --- | --- | --- |
| Suplantación mediante usuarioId del request; uso anónimo | S: suplantación | JWT con firma, iss, aud y exp; binding explícito iss/sub; scopes; usuario del comando derivado del actor validado. Sin IdP configurado se deniega acceso. Aprovisionamiento real pendiente. | infrastructure/security/{SecurityConfiguration,SecuritySettings,JwtActorProvider}.java; application/port/out/{ActorProvider,IdentityAccess}.java; application/service/AuthorizedReservationService.java; persistence/IdentityAccessPersistenceAdapter.java; V3 | P0 crítica |
| Lectura/listado de reservas y pasajeros ajenos | I: divulgación | Propiedad antes de serializar/emitir ETag; listado restringido al actor; ajeno e inexistente devuelven idéntico 404; no-store. | domain/model/Reserva.java; application/service/AuthorizedReservationService.java; infrastructure/config/ReservationConfiguration.java | P0 crítica |
| Modificar/cancelar reservas ajenas aunque se conozca su ETag | T/E: manipulación/elevación | Comprobación de propietario antes del caso de uso; dueño inmutable también en dominio; conserva If-Match y locking optimista. | domain/model/Reserva.java; application/service/AuthorizedReservationService.java | P0 crítica |
| Asociar pasajeros ajenos adivinando IDs | E/I | Permiso explícito usuario/pasajero para POST/PUT; no autorizado e inexistente comparten error de referencia. | application/service/AuthorizedReservationService.java; infrastructure/adapter/out/persistence/IdentityAccessPersistenceAdapter.java; V3 | P0 alta |
| Saturación por volumen/cuerpos/listados/escrituras | D: denegación de servicio | Límites antes de JWT por IP, después por identidad, semáforos, contadores acotados, body 64 KiB, máximo 9 pasajeros y paginación acotada existente. 413/429 sin detalles. Parcial: cuotas distribuidas y crecimiento de outbox pendientes. | infrastructure/security/{RequestSafetyFilter,SecurityProblems,SecuritySettings}.java; infrastructure/adapter/in/rest/{CrearReservaRequest,ActualizarReservaRequest}.java | P1 alta |
| Dependencia externa colgada | D | Se conserva límite de llamadas concurrentes y ausencia de reintentos; respuesta acotada. Parcial: no se añade timeout por restricción vigente, por lo que no se elimina la espera indefinida. | infrastructure/adapter/out/airport/RestCityLookupClient.java; ADR 0012 | P1 alta |
| Credenciales locales/rol de BD con privilegios excesivos | S/E/T | Variables externas, roles separados runtime/Flyway en prod, rechazo de contraseña local y comprobación de privilegios reales de runtime. Plantilla DBA de grants mínimos. Aprovisionamiento y rotación reales pendientes. | infrastructure/security/ProductionSecurityGuard.java; application-prod.properties; scripts/runtime-role-grants.sql | P1 alta |
| Interceptación de tráfico y credenciales | I/T/S | Perfil prod exige TLS entrante, PostgreSQL verify-full, proveedor HTTPS y Redis TLS con contraseña cuando se habilita. Certificados, redes y despliegue reales pendientes. | infrastructure/security/{ProductionSecurityGuard,SecuritySettings}.java; application-prod.properties | P1 alta |
| PII en outbox/logs/caché/almacenamiento | I | Outbox mínima y minimización lógica de filas previas; no bodies/tokens/excepciones detalladas en logs; no caché sensible; DTO sólo para propietario. Parcial: pasajeros siguen en claro dentro de PostgreSQL; cifrado de volumen/WAL/backups pendiente. | infrastructure/adapter/out/persistence/ReservationPersistenceAdapter.java; V3; infrastructure/security/RequestSafetyFilter.java; infrastructure/adapter/in/rest/ReservationExceptionHandler.java; application.properties | P0 alta |
| Repudio de cambios y lecturas sensibles | R: repudio | Auditoría de actor/recurso/versiones transaccional con reserva y outbox; si falla, rollback. Logs de accesos/rechazos con requestId generado. Parcial: colector protegido/WORM, alertas y retención pendientes. | domain/model/ReservationEvent.java; application/service/ReservationService.java; infrastructure/adapter/out/persistence/ReservationPersistenceAdapter.java; V3; infrastructure/security/{RequestSafetyFilter,SecurityProblems}.java | P1 alta |
| Conflictos/interferencia entre usuarios por clave de idempotencia global | T/D | UNIQUE(usuario_id, idempotency_key), preservando rechazo concurrente 409 dentro de un usuario. No replay ni reintentos de escrituras. | infrastructure/adapter/out/persistence/ReservaJpa.java; V3; infrastructure/adapter/in/rest/ReservationController.java | P1 media |
| Envenenamiento/lectura de Redis compartido | T/D/I | Caché existente conserva valores públicos mínimos, límites, TTL, namespace y validación; prod exige TLS/contraseña. Parcial: ACL y aislamiento del proveedor administrado pendientes. | infrastructure/security/ProductionSecurityGuard.java; ADR 0012; adaptador de caché existente sin cambios | P2 media |
| Exposición de Swagger/Actuator y métodos no previstos | I/E | operations:read en documentación/métricas, docs deshabilitadas por defecto en prod, health mínimo, resto denyAll. | infrastructure/security/SecurityConfiguration.java; application.properties; application-prod.properties; infrastructure/config/OpenApiConfiguration.java; docs/api/openapi.yaml | P2 media |
| Respuesta externa maliciosa/SSRF por configuración comprometida | S/I/D/T | JSON acotado a 64 KiB/profundidad 20/100 resultados, validación de estructura y content-type; distingue 4xx/5xx; URLs no provienen de requests y no sigue redirecciones. Parcial: control de configuración y egress requieren despliegue. | infrastructure/adapter/out/airport/RestCityLookupClient.java; infrastructure/security/ProductionSecurityGuard.java; ADR 0012 | P2 media |
| Falsificación/replay de futuros pagos o callbacks | S/T/R | No existen endpoints de pago/webhook ni un contrato real: no se simula seguridad productiva para una integración inexistente. Requiere autenticación de mensajes, firma, antireplay y reconciliación al implementarla. | ADR 0012 (pendiente, sin endpoint nuevo) | P1 futura alta |

## Evidencia y adaptación de pruebas

Resultado ejecutado: **142 unitarias/de arquitectura + 24 de integración, cero fallos, errores u omisiones**. BUILD SUCCESS en `.tools/stage12-final.log`; informes Maven en `target/surefire-reports` y `target/failsafe-reports`. Se usaron PostgreSQL y Redis locales de Docker Desktop, sin proveedor externo real. El YAML OpenAPI 3.0.3 / contrato 1.3.0 pasó validación estructural y comparación completa con el generado por la aplicación.

| Pruebas | Rechazos y garantías comprobadas |
| --- | --- |
| SecurityHttpTest | Anónimo, token inválido, firma incorrecta, expiración, issuer y audiencia incorrectos: 401; scopes insuficientes: 403; body excesivo: 413 |
| SecurityPolicyTest | Expiración obligatoria, audiencia, configuración incompleta/insegura, decoder cerrado por defecto, cuota 429, producción sin TLS/credenciales adecuadas y rol capaz de alterar auditoría |
| AuthorizedReservationServiceTest | Propiedad en GET/PUT/DELETE, identidad del body, permisos de pasajeros, listado propio, dueño inmutable |
| PostgresPersistenceIT | HTTP con JWT firmados de prueba; ajeno/inexistente idéntico 404; conocer ETag no concede acceso; identidad no vinculada/deshabilitada rechazada; permisos de pasajeros; UNIQUE por usuario; auditoría de actor y rollback si falla; outbox sin PII; concurrencia y contrato |
| RestCityLookupClientTest | Respuesta demasiado grande rechazada; se mantienen pruebas de 200 vacío, errores y datos inválidos |
| ArchitectureTest | Dominio/aplicación no dependen de Spring Security ni de infrastructure.security; demás límites hexagonales preservados |

Los tests MVC de contrato existentes usan un usuario de prueba con scopes para seguir verificando DTOs/headers; los tests de seguridad comprueban aparte tokens realmente firmados con clave efímera. Rutas/métodos antes 404/405 ahora esperan 403 para un actor autenticado por la política denyAll. Las pruebas históricas de persistencia instancian el servicio puro sin contexto HTTP; el bean productivo siempre está autorizado. Las pruebas de outbox esperan metadatos en lugar del agregado sensible. La migración esperada incluye V3. Estas adaptaciones preservan la intención original sin eliminar las pruebas de acceso indebido.

## Configuración pendiente y amenazas abiertas

1. **IdP real:** definir issuer, audience, JWKS HTTPS/RS256 y scopes; configurar las tres variables OIDC y aprovisionar bindings/permisos verificados. No se generaron claves de producción ni se contactó un IdP. Los JWT simulados viven sólo en src/test. Revocación inmediata de tokens individuales/gestión de sesiones requiere capacidades del IdP; deshabilitar el binding bloquea nuevas operaciones.
2. **Datos en reposo:** no hay cifrado de campos JPA. Elegir almacenamiento y KMS, cifrar volúmenes, WAL y backups, definir rotación, restauración y retención. Si el modelo de amenaza incluye al administrador de BD, diseñar cifrado de campos con claves fuera de PostgreSQL. V3 no borra copias físicas antiguas. Este riesgo no está cerrado.
3. **Despliegue:** configurar certificados, cuentas no propietarias, separación de migraciones, red PostgreSQL/Redis privada y ACL. El guard comprueba condiciones básicas, no certifica toda la infraestructura ni sus membresías transitivas. Las credenciales de Compose son sólo ejemplos locales.
4. **Abuso y trazabilidad:** gateway con cuotas globales, protección DDoS/slow clients, colector seguro, retención/alertas y control de volumen outbox. Los límites locales se multiplican al escalar instancias y pueden afectar NAT/proxies; deben calibrarse.
5. **Integraciones:** elegir proveedor y contrato real, secretos en gestor con rotación y egress restringido. Sin timeouts HTTP, una llamada puede quedar colgada: cambiar esta restricción requiere una decisión posterior. No se agregan reintentos de escrituras.
6. **Notificaciones/pagos:** el worker real y callbacks no están implementados; necesitan autenticación, firma/antireplay, minimización y pruebas propias antes de habilitarse. La outbox es un contrato interno mínimo; el consumidor futuro deberá obtener sólo los datos autorizados necesarios.
7. **Frontends:** acordar orígenes CORS explícitos. Hoy no hay allowlist permisiva. Se usa Bearer stateless sin cookies; si se añaden cookies debe revisarse CSRF. Administradores/partners no tienen bypass de propiedad implícito.

## Verificación reproducible

Desde la raíz del proyecto, con Java 21 y Docker Desktop usando contenedores Linux:

```powershell
# Unitarias, seguridad y arquitectura; sin servicios externos
.\mvnw.cmd clean verify
# Suite completa: inicia PostgreSQL/Redis locales y ejecuta perfil integration
.\scripts\docker-dev.ps1 Test -MavenRepository .tools/repository
# Equivalente Maven con TEST_DATABASE_* / TEST_REDIS_* ya configurados
.\mvnw.cmd -Pintegration verify
```

El comando ejecutado en este entorno fue `scripts/docker-dev.ps1 -Action Test -MavenRepository .tools/repository`. No debe usarse una base de producción para tests. El script usa esquemas/namespaces de prueba aislados. Importar el pom.xml del ZIP en el IDE. El ZIP excluye .env, credenciales, repositorio Maven, logs y resultados temporales; contiene las fuentes y documentación necesarias.

## Archivos creados/modificados y contenido completo

Las secciones siguientes contienen los archivos completos de esta etapa, agrupados por paquete. Los demás archivos del proyecto están incluidos en el ZIP Maven. La documentación de etapas anteriores se conserva como historial.

### .

#### pom.xml — Modificado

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
        <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-security</artifactId></dependency>
        <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-oauth2-resource-server</artifactId></dependency>
        <dependency><groupId>org.springframework.security</groupId><artifactId>spring-security-test</artifactId><scope>test</scope></dependency>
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

#### README.md — Modificado

````markdown
# Reservas de vuelos — API HTTP y arquitectura hexagonal

Java 21, Spring Boot 3.5.16, Maven, PostgreSQL, Spring Data JPA y Flyway. Importar `pom.xml` en el IDE.

La entrega actual de seguridad está en [docs/12-remediacion-seguridad.md](docs/12-remediacion-seguridad.md), con matriz, fuentes completas y verificaciones; decisiones en [ADR 0012](docs/adr/0012-jwt-ownership-and-security-boundaries.md). Las secciones anteriores describen el historial: cualquier referencia antigua a acceso sin seguridad queda sustituida por esta etapa.

## Seguridad — etapa 12

### Abrir Swagger en desarrollo local

Detener la instancia anterior y ejecutar desde la raíz del proyecto:

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=local"
```

En IntelliJ, establecer `local` en **Run → Edit Configurations → Active profiles** (o añadir `--spring.profiles.active=local` en Program arguments) y reiniciar. Abrir http://localhost:8080/swagger-ui/index.html. El perfil local permite GET/HEAD de Swagger y OpenAPI sin token y escucha en 127.0.0.1. Las reservas y las métricas siguen protegidas. Para ejecutar operaciones desde Swagger se necesita un JWT real válido y la vinculación de usuario correspondiente; abrir la documentación no concede acceso a reservas.

Sin el perfil local, la documentación mantiene el requisito `operations:read`. Si también está activo `prod`, no se aplica la excepción local. Las pruebas `LocalDocumentationSecurityTest` y `ProductionDocumentationSecurityTest` verifican esta separación. Esta excepción sustituye únicamente el requisito de autenticación de documentación local descrito en la entrega original.

Validación del 3 de noviembre de 2026: **BUILD SUCCESS**, 142 pruebas unitarias/de arquitectura y 24 de integración, sin fallos, errores ni omisiones. PostgreSQL y Redis reales en Docker Desktop; JWT de prueba firmados con claves efímeras exclusivamente en tests. OpenAPI 3.0.3, versión del contrato 1.3.0, validado y comparado íntegramente con el runtime.

Las reservas requieren `Authorization: Bearer <token>` válido. Lecturas: scope `reservations:read`; escrituras: `reservations:write`. Swagger, OpenAPI runtime y métricas requieren `operations:read`; este scope no permite acceder a reservas ajenas. Sólo health mínimo es anónimo. Sin proveedor configurado, health puede responder UP y las reservas responden 401: no se habilitan tokens falsos ni un bypass local.

Para conectar un IdP real, configurar conjuntamente `OIDC_ISSUER`, `OIDC_AUDIENCE` y `OIDC_JWK_SET_URI` con los valores acordados (URLs HTTPS). Se validan firma RS256, emisor, audiencia, subject y expiración. Aprovisionar de forma administrativa y verificada `identity_binding(issuer, subject, usuario_id, enabled)` y `usuario_pasajero_permiso(usuario_id, pasajero_id)` después de Flyway V3. No se crean asociaciones automáticas ni endpoints de administración. Un token válido sin vinculación habilitada recibe 403. Las reservas ajenas y las inexistentes responden el mismo 404; el listado siempre se limita al usuario autenticado.

POST/PUT admiten como máximo 9 pasajeros. El body está acotado a 64 KiB y existen límites locales de solicitudes/concurrencia, configurables con `reservations.security.requests-per-minute`, `max-concurrent` y `max-body-bytes`. Los nuevos estados 401/403/413/429 y headers están reflejados en el YAML. No hay caché de pasajeros, reservas ni pagos. La outbox guarda metadatos y cada escritura registra auditoría transaccional.

El perfil `prod` exige `DB_URL` con TLS verify-full, `DB_USER`, `DB_PASSWORD`, `DB_MIGRATION_USER`, `DB_MIGRATION_PASSWORD`, `TLS_KEYSTORE` y `TLS_KEYSTORE_PASSWORD`. Revisar los nombres exactos en `application-prod.properties` antes de desplegar. Usa roles distintos y la plantilla DBA `scripts/runtime-role-grants.sql`; la cuenta runtime no puede alterar la auditoría ni crear objetos. No guardar valores reales en el repositorio. Swagger está deshabilitado por defecto en prod; habilitarlo expresamente con `API_DOCS_ENABLED=true` sigue exigiendo autenticación.

**Pendiente antes de producción:** IdP y aprovisionamiento real de identidades/permisos, certificados, roles PostgreSQL, cifrado de volúmenes/WAL/backups y colector de auditoría protegido. Los campos de pasajeros no están cifrados por la aplicación. Los límites por instancia no sustituyen un gateway distribuido. El cliente externo conserva la restricción de no configurar timeouts ni reintentos; el riesgo de llamadas colgadas permanece. No se contactaron proveedores externos reales.

```powershell
# Pruebas unitarias y arquitectura
.\mvnw.cmd clean verify
# Suite completa con PostgreSQL y Redis locales en Docker Desktop
.\scripts\docker-dev.ps1 Test -MavenRepository .tools/repository
```

La entrega HTTP histórica está en [docs/07-adaptador-http.md](docs/07-adaptador-http.md), el cliente externo en [docs/08-adaptador-rest-externo.md](docs/08-adaptador-rest-externo.md) y la caché en [docs/10-cache.md](docs/10-cache.md).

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


### docs/adr

#### docs/adr/0012-jwt-ownership-and-security-boundaries.md — Nuevo

````markdown
# ADR 0012 — JWT, propiedad de reservas y límites de seguridad

Fecha: 2026-11-03. Estado: implementado con dependencias de despliegue pendientes.

Actualización de desarrollo local: el perfil explícito `local`, siempre que no esté activo `prod`, permite GET/HEAD anónimos de `/swagger-ui.html`, `/swagger-ui/**`, `/v3/api-docs/**` y `/v3/api-docs.yaml`. Escucha en loopback. Las reservas y Actuator mantienen su autenticación. Fuera de esta excepción siguen vigentes los requisitos de documentación descritos abajo. No se generan tokens locales ni se modifica la validación JWT. Se aplica la primera regla coincidente, conforme a [Spring Security](https://docs.spring.io/spring-security/reference/servlet/authorization/authorize-http-requests.html).

## Identidad y permisos

Se conserva el paquete real `com.example.reservations` y `/api/v1/reservas`. Spring Security sólo aparece en infrastructure. El dominio define `Reserva.requireOwner`; la aplicación aplica propiedad, permisos de pasajeros y restricción de listados mediante `AuthorizedReservationService`. Ningún controller recibe un servicio sin autorización: el único bean que implementa ReservationUseCases/ListReservationsUseCase es el decorador autorizado. El núcleo sin autorización se instancia internamente y en pruebas de persistencia; no se expone como bean ni endpoint.

El backend es un resource server, no un emisor de tokens. No hay login local, contraseñas de usuarios, claves privadas productivas, usuario administrador implícito ni bypass de desarrollo. Sin configuración de identidad, el servidor puede arrancar pero rechaza todos los Bearer tokens y no permite acceso anónimo a reservas. El único acceso anónimo permitido es health mínimo.

Configurar conjuntamente `OIDC_ISSUER`, `OIDC_AUDIENCE` y `OIDC_JWK_SET_URI`. Las URLs deben ser HTTPS. Nimbus valida firma RSA/RS256 contra el JWKS configurado; no utiliza una URL enviada en el token. Se validan emisor exacto, audiencia, expiración obligatoria y subject no vacío. Se conserva la tolerancia temporal estándar de Spring Security (60 segundos), por lo que el IdP y el servidor necesitan relojes sincronizados. No se acepta un token simplemente decodificado ni se confía en un usuarioId arbitrario dentro de sus claims.

La vinculación `(issuer, subject) -> usuario_id` vive en `identity_binding`; sólo filas enabled permiten operar. Debe aprovisionarla un operador autorizado después de verificar la identidad real. No se inventa una vinculación para usuarios antiguos ni se utiliza el email como identidad. Cada lookup consulta la base: no se cachean identidades, permisos o reservas. Deshabilitar una vinculación impide nuevas operaciones sin esperar a que expire el JWT. La revocación de tokens robados antes de su expiración requiere capacidades del IdP/introspección y sigue pendiente.

| Endpoint | Requisito |
| --- | --- |
| GET/HEAD individual | reservations:read, identidad vinculada y propietario |
| GET listado | reservations:read; siempre filtra por el usuario vinculado. usuarioId ajeno: 403 |
| POST | reservations:write; usuarioId del body debe coincidir con el vinculado; permisos explícitos sobre todos los pasajeros |
| PUT | reservations:write; propietario, pasajeros autorizados e If-Match vigente |
| DELETE | reservations:write; propietario e If-Match vigente |
| Swagger/OpenAPI, Actuator metrics/info | operations:read; sin acceso implícito a reservas ajenas |
| Health mínimo | Anónimo; sin detalles de base, credenciales o componentes |
| Otros métodos/rutas | Denegados por defecto |

Los scopes se leen de `scope`/`scp` mediante el conversor estándar. El IdP debe impedir que clientes se autoasignen scopes. No existe rol administrador que salte la propiedad. Agencies/partners con delegación de negocio requieren un modelo explícito futuro.

Referencia de validación y scopes: [Spring Security Resource Server JWT](https://docs.spring.io/spring-security/reference/6.5/servlet/oauth2/resource-server/jwt.html).

## Propiedad, pasajeros y concurrencia

Una reserva ajena y una inexistente producen el mismo 404 y mensaje público. La comprobación de propiedad sucede antes de devolver DTO/ETag o procesar una modificación. Conocer un ID o ETag ajeno no habilita acceso. Se mantiene locking optimista; no se cachean reservas ni sus versiones. No se promete igualar tiempos de ejecución de recursos existentes/inexistentes.

Para POST/PUT se exige la relación `usuario_pasajero_permiso`. Un pasajero inexistente y uno no autorizado producen el mismo error de referencia 404. Los permisos iniciales no se infieren automáticamente de datos antiguos: deben revisarse y aprovisionarse. El acceso a una reserva histórica sigue basándose en su propietario; una futura política de consentimiento/revocación sobre datos de pasajeros debe especificar su efecto sobre el historial.

El usuario del POST se deriva de la identidad vinculada después de comprobar que el campo del contrato coincide. El campo permanece requerido para no cambiar la forma del DTO. El propietario de una reserva es inmutable también en el dominio. Las listas sin filtro explícito quedan acotadas al actor; un cursor de otro usuario no puede producir un listado ajeno porque el cursor debe coincidir con el filtro de propietario.

V3 cambia la unicidad de idempotencia a `(usuario_id, idempotency_key)`. La misma clave por el mismo usuario sigue devolviendo 409 incluso con otro body; no hay replay de respuesta. Otro usuario puede usar esa clave sin interferir. No se reintenta ninguna escritura.

## Datos sensibles y auditoría

Los DTOs de reservas siguen mostrando pasajeros exclusivamente al propietario autorizado. No se agregan datos de pago. Todas las respuestas de reservas, errores de seguridad y 304 conservan no-store. La caché sólo contiene códigos públicos y booleanos.

La outbox deja de serializar el agregado: guarda eventId, tipo, reservationId, reservationVersion y occurredAt. V3 minimiza también el JSON de eventos existentes. Esto elimina la copia lógica adicional de pasajeros, pero no borra versiones físicas antiguas de páginas, WAL o backups: su cifrado, retención y eliminación requieren administración de PostgreSQL/almacenamiento. El worker de notificaciones todavía no existe; deberá obtener los datos mínimos necesarios por un canal autorizado.

Cada escritura persistida añade un registro a `reservation_security_audit` en la misma transacción que reserva y outbox: actorId, recurso, evento, acción, versión previa/resultante y fecha. Un fallo de auditoría revierte toda la escritura. No-ops no producen un nuevo evento persistido; sí dejan el registro HTTP. Las llamadas HTTP productivas tienen actor vinculado; las llamadas internas históricas de las pruebas pueden registrar actorId null, que significa sistema/no atribuido, nunca una identidad inventada.

Los logs HTTP registran requestId generado por servidor, etapa, referencia SHA-256 de la identidad/IP, método de una lista fija, ID numérico de reserva o marcador genérico y estado. No registran bodies, Authorization, query strings, nombres, nacimiento, API keys o mensajes de excepciones. La referencia es seudónima, no anónima; los IDs/logs siguen requiriendo acceso restringido y retención. Los rechazos JWT se registran sin reproducir el token. Se desactiva logging de parámetros y del helper SQL que puede imprimir valores. Los errores inesperados registran sólo el tipo de excepción.

La auditoría HTTP va al logger `security.audit`; necesita un colector externo con retención y protección contra alteraciones. No es almacenamiento WORM por sí mismo. La auditoría de escrituras es transaccional, pero su inmutabilidad frente a administradores de base también requiere controles operativos. No se reconstruye atribución histórica anterior a V3.

## Protección en reposo y perfiles

**Los campos de pasajero en PostgreSQL no están cifrados por la aplicación.** Se evita su duplicación en outbox/logs/caché, se impone control de acceso y se exige mínimo privilegio productivo, pero el cifrado del volumen, WAL y backups queda pendiente de elegir y configurar almacenamiento/KMS. No se genera una clave productiva ni se inventa un esquema de cifrado sin estrategia de rotación/restauración. Este riesgo de divulgación en reposo no está cerrado.

El perfil `prod` exige credenciales externas de ejecución y migración distintas, URL PostgreSQL con sslmode=verify-full, TLS entrante con keystore externo, identidad configurada y HTTPS para el proveedor. Redis habilitado requiere TLS y credenciales. Se comprueba en la base que el rol de ejecución no sea superusuario, creador de roles/bases ni pueda modificar/eliminar/truncar auditoría o crear objetos en el esquema.

`scripts/runtime-role-grants.sql` es una plantilla de aprovisionamiento DBA para un rol dedicado, no propietario y sin membresías elevadas. No crea contraseñas ni se ejecuta automáticamente. Las migraciones permanecen versionadas en Flyway. Los valores locales de Compose son ejemplos de desarrollo y el guard productivo rechaza la contraseña local. No se reemplazan cuentas existentes ni se cambian permisos de la base del usuario automáticamente.

La terminación TLS implementada en prod es en Spring Boot. Si se utiliza un ingress TLS, debe diseñarse y probarse un perfil alternativo con proxies confiables; no confiar directamente en X-Forwarded-* de cualquier cliente. CORS permanece cerrado por defecto; definir allowlist de orígenes reales cuando existan frontends. CSRF se desactiva sólo porque esta API usa Authorization Bearer, sesiones stateless y ningún mecanismo de autenticación por cookies. Si se incorporan cookies, debe revisarse.

## Recursos e integraciones

Máximo 9 pasajeros y body HTTP de 64 KiB por defecto. Un filtro limita antes de validar JWT por dirección de conexión (sin confiar en X-Forwarded-For), y otro por identidad validada. Valores por instancia: 120 solicitudes/minuto por identidad, cinco veces ese límite por IP de entrada, 64 solicitudes simultáneas por fase y hasta 10000 contadores por ventana. Se devuelven 413/429 sanitizados; no se reintenta. El agrupamiento por IP puede afectar usuarios detrás de NAT/proxies y debe calibrarse. Límites distribuidos, DDoS y cuotas comerciales persistentes requieren gateway/infraestructura adicionales.

La respuesta del proveedor de ciudades se limita a 64 KiB, JSON de profundidad máxima 20 y 100 resultados. Se mantienen la validación estructural, distinción 4xx/5xx, redirects deshabilitados y secretos externos por configuración. La URL no es controlable por un request público; proteger configuración y limitar egress siguen siendo requisitos operativos.

No se cambia la restricción anterior de no definir timeouts del catálogo ni se introducen reintentos. Las llamadas colgadas siguen siendo un riesgo de disponibilidad, contenido pero no eliminado por límites. Resolverlo requiere revisar esa restricción.
````


### docs/api

#### docs/api/openapi.yaml — Modificado

````yaml
openapi: 3.0.3
info:
  description: "API protegida por JWT y propiedad de reserva. UsuarioId debe coincidir\
    \ con la identidad vinculada; listados restringidos al propietario. Pasajeros\
    \ requieren permiso explícito. Idempotency-Key es única por usuario. DTOs propios,\
    \ UTC, importes decimales, ETag/If-Match. Máximo 9 pasajeros y body 64 KiB por\
    \ defecto. No-store en respuestas sensibles."
  title: API de reservas de vuelos
  version: 1.3.0
servers:
- url: /api/v1
security:
- bearerAuth: []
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
            X-Request-ID:
              schema:
                type: string
                format: uuid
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
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "400":
          $ref: "#/components/responses/SolicitudInvalida"
        "401":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: Token ausente o inválido
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            WWW-Authenticate:
              schema:
                type: string
                example: Bearer
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "403":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: "Scope insuficiente, identidad no vinculada o usuarioId incompatible"
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "429":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: Cuota local o concurrencia excedida
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            Retry-After:
              schema:
                type: string
                example: "60"
            X-Request-ID:
              schema:
                type: string
                format: uuid
        default:
          $ref: "#/components/responses/ErrorServicio"
      summary: Listar reservas con cursor
      tags:
      - Reservas
    post:
      description: "Referencias existentes autorizadas. usuarioId debe coincidir con\
        \ la identidad JWT vinculada. Idempotency-Key es única por usuario: reutilizarla\
        \ devuelve 409. No se crean maestros. Valida aeropuertos y fechas futuras.\
        \ Notificación asíncrona."
      operationId: crearReserva
      parameters:
      - description: "Clave única por usuario y operación, generada por el cliente."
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
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "400":
          $ref: "#/components/responses/SolicitudInvalida"
        "401":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: Token ausente o inválido
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            WWW-Authenticate:
              schema:
                type: string
                example: Bearer
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "403":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: "Scope insuficiente, identidad no vinculada o usuarioId incompatible"
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "404":
          $ref: "#/components/responses/NoEncontrado"
        "409":
          $ref: "#/components/responses/Conflicto"
        "413":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: Cuerpo demasiado grande
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "429":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: Cuota local o concurrencia excedida
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            Retry-After:
              schema:
                type: string
                example: "60"
            X-Request-ID:
              schema:
                type: string
                format: uuid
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
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "400":
          $ref: "#/components/responses/SolicitudInvalida"
        "401":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: Token ausente o inválido
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            WWW-Authenticate:
              schema:
                type: string
                example: Bearer
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "403":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: "Scope insuficiente, identidad no vinculada o usuarioId incompatible"
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "404":
          $ref: "#/components/responses/NoEncontrado"
        "409":
          $ref: "#/components/responses/Conflicto"
        "429":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: Cuota local o concurrencia excedida
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            Retry-After:
              schema:
                type: string
                example: "60"
            X-Request-ID:
              schema:
                type: string
                format: uuid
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
            X-Request-ID:
              schema:
                type: string
                format: uuid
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
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "400":
          $ref: "#/components/responses/SolicitudInvalida"
        "401":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: Token ausente o inválido
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            WWW-Authenticate:
              schema:
                type: string
                example: Bearer
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "403":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: "Scope insuficiente, identidad no vinculada o usuarioId incompatible"
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "404":
          $ref: "#/components/responses/NoEncontrado"
        "429":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: Cuota local o concurrencia excedida
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            Retry-After:
              schema:
                type: string
                example: "60"
            X-Request-ID:
              schema:
                type: string
                format: uuid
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
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "400":
          $ref: "#/components/responses/SolicitudInvalida"
        "401":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: Token ausente o inválido
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            WWW-Authenticate:
              schema:
                type: string
                example: Bearer
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "403":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: "Scope insuficiente, identidad no vinculada o usuarioId incompatible"
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "404":
          $ref: "#/components/responses/NoEncontrado"
        "409":
          $ref: "#/components/responses/Conflicto"
        "413":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: Cuerpo demasiado grande
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            X-Request-ID:
              schema:
                type: string
                format: uuid
        "429":
          content:
            application/problem+json:
              schema:
                $ref: "#/components/schemas/ErrorResponse"
          description: Cuota local o concurrencia excedida
          headers:
            Cache-Control:
              description: No almacenar respuestas con datos sensibles
              schema:
                type: string
                enum:
                - no-store
            Retry-After:
              schema:
                type: string
                example: "60"
            X-Request-ID:
              schema:
                type: string
                format: uuid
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
          maxItems: 9
          minItems: 0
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
          maxItems: 9
          minItems: 0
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
  securitySchemes:
    bearerAuth:
      bearerFormat: JWT
      description: "JWT firmado: iss, aud, exp y sub obligatorios. Scopes reservations:read\
        \ para GET y reservations:write para escrituras. Identidad vinculada en PostgreSQL."
      scheme: bearer
      type: http
````


### scripts

#### scripts/runtime-role-grants.sql — Nuevo

````sql
-- Plantilla de aprovisionamiento DBA, posterior a Flyway V3. No crea usuarios/contraseñas.
-- psql ... -v runtime_role=ROL_REAL -v app_schema=ESQUEMA_REAL -f scripts/runtime-role-grants.sql
-- El rol debe ser dedicado, no propietario, NOSUPERUSER NOCREATEDB NOCREATEROLE y sin membresías elevadas.
GRANT USAGE ON SCHEMA :"app_schema" TO :"runtime_role";
GRANT SELECT ON :"app_schema".usuario, :"app_schema".pasajero, :"app_schema".itinerario,
    :"app_schema".itinerario_segmento, :"app_schema".segmento,
    :"app_schema".identity_binding, :"app_schema".usuario_pasajero_permiso TO :"runtime_role";
GRANT SELECT, INSERT, UPDATE ON :"app_schema".reserva TO :"runtime_role";
GRANT SELECT, INSERT, DELETE ON :"app_schema".reserva_pasajero TO :"runtime_role";
GRANT INSERT ON :"app_schema".reservation_outbox, :"app_schema".reservation_security_audit TO :"runtime_role";
GRANT USAGE, SELECT ON SEQUENCE :"app_schema".reserva_id_seq TO :"runtime_role";
````


### src/main/java/com/example/reservations/application/exception

#### src/main/java/com/example/reservations/application/exception/ForbiddenOperationException.java — Nuevo

````java
package com.example.reservations.application.exception;
public final class ForbiddenOperationException extends RuntimeException {
    public ForbiddenOperationException() { super("Operación no permitida"); }
}
````


### src/main/java/com/example/reservations/application/port/out

#### src/main/java/com/example/reservations/application/port/out/ActorProvider.java — Nuevo

````java
package com.example.reservations.application.port.out;
/** Identidad validada por infraestructura; no acepta IDs proporcionados por el consumidor. */
public interface ActorProvider { long currentUserId(); }
````

#### src/main/java/com/example/reservations/application/port/out/IdentityAccess.java — Nuevo

````java
package com.example.reservations.application.port.out;
import java.util.Optional;
import java.util.Set;
public interface IdentityAccess {
    Optional<Long> findUser(String issuer, String subject);
    boolean canUsePassengers(long userId, Set<Long> passengerIds);
}
````


### src/main/java/com/example/reservations/application/service

#### src/main/java/com/example/reservations/application/service/AuthorizedReservationService.java — Nuevo

````java
package com.example.reservations.application.service;
import com.example.reservations.application.port.in.*;
import com.example.reservations.application.port.out.*;
import com.example.reservations.application.exception.ForbiddenOperationException;
import com.example.reservations.domain.model.*;
import com.example.reservations.domain.exception.*;
/** Política de propiedad sin dependencias de Spring Security. El único bean de casos de uso es este. */
public final class AuthorizedReservationService implements ReservationUseCases, ListReservationsUseCase {
    private final ReservationUseCases core;
    private final ListReservationsUseCase listing;
    private final ActorProvider actors;
    private final IdentityAccess access;
    public AuthorizedReservationService(ReservationUseCases core, ListReservationsUseCase listing, ActorProvider actors, IdentityAccess access) {
        this.core = core; this.listing = listing; this.actors = actors; this.access = access;
    }
    @Override public Reserva find(Long id) {
        long actor = actors.currentUserId();
        Reserva result = core.find(id);
        result.requireOwner(actor);
        return result;
    }
    private void validate(DatosReserva data, long actor) {
        if (data.usuarioId() != actor) throw new ForbiddenOperationException();
        if (data.pasajeroIds().size() > 9) throw new DomainException("Demasiados pasajeros");
        if (!access.canUsePassengers(actor, data.pasajeroIds())) throw new ReferenceNotFoundException("pasajeros", "no disponible");
    }
    @Override public Reserva create(DatosReserva data, String key) {
        long actor = actors.currentUserId(); validate(data, actor);
        return core.create(new DatosReserva(actor, data.itinerarioId(), data.pasajeroIds()), key);
    }
    @Override public Reserva modify(Long id, long version, DatosReserva data) {
        Reserva owned = find(id);
        validate(data, owned.usuario().id());
        return core.modify(id, version, data);
    }
    @Override public Reserva cancel(Long id, long version) { find(id); return core.cancel(id, version); }
    @Override public ReservationPage list(ReservationQuery query) {
        long actor = actors.currentUserId();
        if (query.usuarioId() != null && query.usuarioId() != actor) throw new ForbiddenOperationException();
        return listing.list(new ReservationQuery(actor, query.estado(), query.limite(), query.cursor()));
    }
}
````

#### src/main/java/com/example/reservations/application/service/ReservationService.java — Modificado

````java
package com.example.reservations.application.service;
import com.example.reservations.domain.model.*;
import com.example.reservations.application.port.in.ReservationUseCases;
import com.example.reservations.application.port.out.*;
import com.example.reservations.domain.exception.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
public final class ReservationService implements ReservationUseCases {
    private final ReservationStore store;
    private final BookingCatalog catalog;
    private final AirportCatalog airports;
    private final Clock clock;
    private final java.util.function.Supplier<Long> actor;
    public ReservationService(ReservationStore store, BookingCatalog catalog, AirportCatalog airports, Clock clock) {
        this(store, catalog, airports, clock, () -> null);
    }
    public ReservationService(ReservationStore store, BookingCatalog catalog, AirportCatalog airports, Clock clock, java.util.function.Supplier<Long> actor) {
        this.actor = Objects.requireNonNull(actor);
        this.store = Objects.requireNonNull(store);
        this.catalog = Objects.requireNonNull(catalog);
        this.airports = Objects.requireNonNull(airports);
        this.clock = Objects.requireNonNull(clock);
    }
    @Override public Reserva create(DatosReserva datos, String idempotencyKey) {
        Reserva nueva = resolve(datos, idempotencyKey);
        return persist(nueva, -1, ReservationEvent.Type.CREATED);
    }
    @Override public Reserva find(Long id) {
        if (Objects.requireNonNull(id) <= 0) throw new IllegalArgumentException("ID inválido");
        return store.findById(id).orElseThrow(() -> new ReservationNotFoundException(id));
    }
    @Override public Reserva modify(Long id, long expectedVersion, DatosReserva datos) {
        Reserva actual = current(id, expectedVersion);
        if (actual.estado() == Reserva.Estado.CANCELADA) throw new ReservationNotModifiableException();
        Reserva resolved = resolve(datos, actual.idempotencyKey());
        Reserva changed = actual.modificar(resolved.usuario(), resolved.itinerario(), resolved.pasajeros());
        if (changed == actual) return actual;
        return persist(changed, expectedVersion, ReservationEvent.Type.MODIFIED);
    }
    @Override public Reserva cancel(Long id, long expectedVersion) {
        Reserva actual = current(id, expectedVersion);
        Reserva changed = actual.cancelar();
        if (changed == actual) return actual;
        return persist(changed, expectedVersion, ReservationEvent.Type.CANCELLED);
    }
    private Reserva current(Long id, long expectedVersion) {
        if (expectedVersion < 0) throw new IllegalArgumentException("Versión esperada negativa");
        Reserva actual = find(id);
        if (actual.version() != expectedVersion) throw new VersionConflictException();
        return actual;
    }
    private Reserva resolve(DatosReserva datos, String key) {
        Objects.requireNonNull(datos);
        Usuario usuario = catalog.findUsuario(datos.usuarioId())
                .orElseThrow(() -> new ReferenceNotFoundException("usuario", datos.usuarioId()));
        Itinerario itinerario = catalog.findItinerario(datos.itinerarioId())
                .orElseThrow(() -> new ReferenceNotFoundException("itinerario", datos.itinerarioId()));
        List<Pasajero> pasajeros = catalog.findPasajeros(datos.pasajeroIds());
        Set<Long> encontrados = pasajeros.stream().map(Pasajero::id).collect(Collectors.toSet());
        if (!encontrados.equals(datos.pasajeroIds()))
            throw new ReferenceNotFoundException("pasajeros", datos.pasajeroIds());
        LocalDateTime ahora = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        Set<String> verificados = new HashSet<>();
        for (ItinerarioSegmento tramo : itinerario.segmentos()) {
            Segmento segmento = tramo.segmento();
            if (!segmento.fecha().isAfter(ahora)) throw new IllegalArgumentException("El segmento debe salir en el futuro");
            for (String code : List.of(segmento.origen(), segmento.destino())) {
                if (verificados.add(code) && !airports.exists(code)) throw new UnknownAirportException(code);
            }
        }
        return Reserva.crear(usuario, itinerario, pasajeros, key);
    }
    private Reserva persist(Reserva reserva, long expectedVersion, ReservationEvent.Type type) {
        return store.saveWithEvent(reserva, expectedVersion,
                new ReservationEvent(UUID.randomUUID(), type, reserva, clock.instant(), actor.get()));
    }
}
````


### src/main/java/com/example/reservations/domain/model

#### src/main/java/com/example/reservations/domain/model/Reserva.java — Modificado

````java
package com.example.reservations.domain.model;
import java.util.*;
public record Reserva(Long id, Usuario usuario, Itinerario itinerario, List<Pasajero> pasajeros,
                      String idempotencyKey, Estado estado, long version) {
    public enum Estado { ACTIVA, CANCELADA }
    public Reserva {
        if (id != null) Reglas.id(id);
        Objects.requireNonNull(usuario, "usuario");
        Objects.requireNonNull(itinerario, "itinerario");
        pasajeros = List.copyOf(Objects.requireNonNull(pasajeros, "pasajeros")).stream()
                .sorted(Comparator.comparing(Pasajero::id)).toList();
        if (pasajeros.isEmpty() || pasajeros.stream().map(Pasajero::id).distinct().count() != pasajeros.size())
            throw new com.example.reservations.domain.exception.DomainException("Pasajeros vacíos o duplicados");
        Reglas.texto(idempotencyKey, 100);
        Objects.requireNonNull(estado, "estado");
        if (version < 0 || (id == null && (version != 0 || estado != Estado.ACTIVA)))
            throw new com.example.reservations.domain.exception.DomainException("Estado o versión inválidos");
    }
    public static Reserva crear(Usuario usuario, Itinerario itinerario, List<Pasajero> pasajeros, String key) {
        return new Reserva(null, usuario, itinerario, pasajeros, key, Estado.ACTIVA, 0);
    }
    public Reserva modificar(Usuario usuario, Itinerario itinerario, List<Pasajero> pasajeros) {
        if (!this.usuario.id().equals(usuario.id())) throw new com.example.reservations.domain.exception.DomainException("Propietario inmutable");
        if (estado == Estado.CANCELADA) throw new com.example.reservations.domain.exception.ReservationNotModifiableException();
        Reserva datos = new Reserva(id, usuario, itinerario, pasajeros, idempotencyKey, estado, version);
        if (equals(datos)) return this;
        return new Reserva(id, usuario, itinerario, pasajeros, idempotencyKey, estado, Math.incrementExact(version));
    }
    public Reserva cancelar() {
        if (estado == Estado.CANCELADA) return this;
        return new Reserva(id, usuario, itinerario, pasajeros, idempotencyKey, Estado.CANCELADA, Math.incrementExact(version));
    }
    public void requireOwner(long userId) {
        if (usuario.id() != userId) throw new com.example.reservations.domain.exception.ReservationNotFoundException(id);
    }
}
````

#### src/main/java/com/example/reservations/domain/model/ReservationEvent.java — Modificado

````java
package com.example.reservations.domain.model;
import java.time.Instant;
import java.util.*;
public record ReservationEvent(UUID eventId, Type type, Reserva reservation, Instant occurredAt, Long actorId) {
    public ReservationEvent(UUID eventId, Type type, Reserva reservation, Instant occurredAt) {
        this(eventId, type, reservation, occurredAt, null);
    }
    public enum Type { CREATED, MODIFIED, CANCELLED }
    public ReservationEvent {
        Objects.requireNonNull(eventId);
        Objects.requireNonNull(type);
        Objects.requireNonNull(reservation);
        Objects.requireNonNull(occurredAt);
    }
    public ReservationEvent withReservation(Reserva persisted) {
        return new ReservationEvent(eventId, type, persisted, occurredAt, actorId);
    }
}
````


### src/main/java/com/example/reservations/infrastructure/adapter/in/rest

#### src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ActualizarReservaRequest.java — Modificado

````java
package com.example.reservations.infrastructure.adapter.in.rest;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.UniqueElements;
import java.util.List;
@Schema(name = "ActualizarReservaRequest", additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record ActualizarReservaRequest(
        @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String itinerarioId,
        @io.swagger.v3.oas.annotations.media.ArraySchema(minItems = 1, uniqueItems = true,
                schema = @Schema(type = "string", minLength = 1, maxLength = 128, pattern = "^[A-Za-z0-9_-]+$"))
        @NotEmpty @Size(max = 9) @UniqueElements List<@NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String> pasajeroIds) {}
````

#### src/main/java/com/example/reservations/infrastructure/adapter/in/rest/CrearReservaRequest.java — Modificado

````java
package com.example.reservations.infrastructure.adapter.in.rest;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.UniqueElements;
import java.util.List;
@Schema(name = "CrearReservaRequest", additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record CrearReservaRequest(
        @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String usuarioId,
        @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String itinerarioId,
        @io.swagger.v3.oas.annotations.media.ArraySchema(minItems = 1, uniqueItems = true,
                schema = @Schema(type = "string", minLength = 1, maxLength = 128, pattern = "^[A-Za-z0-9_-]+$"))
        @NotEmpty @Size(max = 9) @UniqueElements List<@NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String> pasajeroIds) {}
````

#### src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationController.java — Modificado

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
            description = "Referencias existentes autorizadas. usuarioId debe coincidir con la identidad JWT vinculada. Idempotency-Key es única por usuario: reutilizarla devuelve 409. No se crean maestros. Valida aeropuertos y fechas futuras. Notificación asíncrona.")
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
            @Parameter(description = "Clave única por usuario y operación, generada por el cliente.", required = true) String key,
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

#### src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationExceptionHandler.java — Modificado

````java
package com.example.reservations.infrastructure.adapter.in.rest;
import com.example.reservations.domain.exception.*;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.*;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import java.net.URI;
import java.util.List;
@RestControllerAdvice
public class ReservationExceptionHandler extends ResponseEntityExceptionHandler {
    @ExceptionHandler(com.example.reservations.application.exception.ForbiddenOperationException.class)
    ResponseEntity<Object> forbidden(WebRequest request) {
        return problem(403, "OPERACION_NO_PERMITIDA", "La operación no está permitida.", null, request, new HttpHeaders());
    }
    @ExceptionHandler(com.example.reservations.application.exception.ExternalCatalogException.class)
    ResponseEntity<Object> externalCatalog(com.example.reservations.application.exception.ExternalCatalogException ex, WebRequest request) {
        return problem(503, "CATALOGO_NO_DISPONIBLE", "No se pudo verificar el catálogo de ciudades.", null, request, new HttpHeaders());
    }
    @ExceptionHandler({IllegalArgumentException.class, UnknownAirportException.class})
    ResponseEntity<Object> invalid(Exception ex, WebRequest request) {
        return problem(400, "SOLICITUD_INVALIDA", "La solicitud contiene datos inválidos.", null, request, new HttpHeaders());
    }
    @ExceptionHandler(ReservationNotFoundException.class)
    ResponseEntity<Object> notFound(ReservationNotFoundException ex, WebRequest request) {
        return problem(404, "RECURSO_NO_ENCONTRADO", "No se encontró la reserva.", null, request, new HttpHeaders());
    }
    @ExceptionHandler(ReferenceNotFoundException.class)
    ResponseEntity<Object> reference(ReferenceNotFoundException ex, WebRequest request) {
        boolean user = "usuario".equals(ex.resourceType());
        return problem(user ? 400 : 404, user ? "USUARIO_INVALIDO" : "RECURSO_NO_ENCONTRADO",
                user ? "El usuario indicado no es válido." : "No se encontró una referencia de la reserva.",
                null, request, new HttpHeaders());
    }
    @ExceptionHandler(VersionConflictException.class)
    ResponseEntity<Object> stale(VersionConflictException ex, WebRequest request) {
        return problem(409, "REVISION_DESACTUALIZADA", "La reserva cambió; consulta su ETag vigente.",
                null, request, new HttpHeaders());
    }
    @ExceptionHandler(DuplicateReservationException.class)
    ResponseEntity<Object> duplicate(DuplicateReservationException ex, WebRequest request) {
        return problem(409, "CLAVE_IDEMPOTENCIA_UTILIZADA", "La clave de idempotencia ya fue utilizada.",
                null, request, new HttpHeaders());
    }
    @ExceptionHandler(ReservationNotModifiableException.class)
    ResponseEntity<Object> cancelled(ReservationNotModifiableException ex, WebRequest request) {
        return problem(409, "RESERVA_CANCELADA", "No se puede modificar una reserva cancelada.",
                null, request, new HttpHeaders());
    }
    @ExceptionHandler(PersistenceException.class)
    ResponseEntity<Object> unavailable(PersistenceException ex, WebRequest request) {
        return problem(503, "SERVICIO_NO_DISPONIBLE", "No se pudo completar la operación en este momento.",
                null, request, new HttpHeaders());
    }
    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> unexpected(Exception ex, WebRequest request) {
        logger.error("Error interno de reserva; tipo=" + ex.getClass().getSimpleName());
        return problem(500, "ERROR_INTERNO", "No se pudo completar la operación.",
                null, request, new HttpHeaders());
    }
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode status, WebRequest request) {
        List<ApiProblem.DetalleError> details = null;
        if (ex instanceof MethodArgumentNotValidException invalid) {
            details = invalid.getBindingResult().getFieldErrors().stream()
                    .map(e -> new ApiProblem.DetalleError(e.getField(), "Valor inválido")).distinct().limit(20).toList();
        }
        String code = status.value() == 404 ? "RECURSO_NO_ENCONTRADO" : "SOLICITUD_INVALIDA";
        String message = status.value() == 404 ? "No se encontró el recurso." : "La solicitud no es válida para esta operación.";
        if (status.is5xxServerError()) { code = "ERROR_INTERNO"; message = "No se pudo completar la operación."; }
        return problem(status.value(), code, message, details, request, headers);
    }
    private ResponseEntity<Object> problem(int status, String code, String detail,
                                            List<ApiProblem.DetalleError> details, WebRequest request, HttpHeaders source) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(status), detail);
        problem.setType(URI.create("urn:reservations:problem:" + code.toLowerCase(java.util.Locale.ROOT).replace('_', '-')));
        problem.setTitle(HttpStatus.valueOf(status).getReasonPhrase());
        if (request instanceof ServletWebRequest servlet) {
            problem.setInstance(URI.create(servlet.getRequest().getRequestURI()));
        }
        problem.setProperty("codigo", code);
        if (details != null && !details.isEmpty()) problem.setProperty("detalles", details);
        HttpHeaders headers = new HttpHeaders(source);
        headers.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        headers.setCacheControl(CacheControl.noStore());
        return new ResponseEntity<>(problem, headers, status);
    }
}
````


### src/main/java/com/example/reservations/infrastructure/adapter/out/airport

#### src/main/java/com/example/reservations/infrastructure/adapter/out/airport/RestCityLookupClient.java — Modificado

````java
package com.example.reservations.infrastructure.adapter.out.airport;

import com.example.reservations.application.exception.ExternalCatalogException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.ResourceAccessException;
import java.util.Objects;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.*;

/** Contrato provisional: GET /cities?airportCode=LIM -> {"cities":[{"airportCode":"LIM","name":"Lima"}]}. */
public final class RestCityLookupClient implements CityLookupClient {
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper(
            com.fasterxml.jackson.core.JsonFactory.builder().streamReadConstraints(com.fasterxml.jackson.core.StreamReadConstraints.builder()
                    .maxNestingDepth(20).maxStringLength(65536).build()).build());
    private final RestClient client;
    private final String citiesPath;
    public RestCityLookupClient(RestClient client, String citiesPath) {
        this.client = Objects.requireNonNull(client);
        this.citiesPath = Objects.requireNonNull(citiesPath);
    }

    @Override public boolean exists(String airportCode) {
        if (airportCode == null || airportCode.isBlank()) throw new IllegalArgumentException("Código requerido");
        try {
            return Boolean.TRUE.equals(client.get()
                    .uri(builder -> builder.path(citiesPath).queryParam("airportCode", "{code}").build(airportCode))
                    .accept(MediaType.APPLICATION_JSON)
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        // En una búsqueda, un 404 puede significar una ruta mal configurada, no una ciudad ausente.
                        if (response.getStatusCode().is4xxClientError()) throw new ExternalCatalogException(CLIENT_ERROR, status);
                        if (response.getStatusCode().is5xxServerError()) throw new ExternalCatalogException(SERVER_ERROR, status);
                        if (status != 200) throw new ExternalCatalogException(INVALID_RESPONSE, status);
                        try {
                            byte[] bytes = response.getBody().readNBytes(65537);
                            if (bytes.length > 65536) throw new ExternalCatalogException(INVALID_RESPONSE, status);
                            if (bytes.length == 0) return false;
                            MediaType contentType = response.getHeaders().getContentType();
                            if (contentType == null || !MediaType.APPLICATION_JSON.isCompatibleWith(contentType))
                                throw new ExternalCatalogException(INVALID_RESPONSE, status);
                            return containsCity(JSON.readTree(bytes), airportCode);
                        } catch (com.fasterxml.jackson.core.JsonProcessingException | RestClientException ex) {
                            throw new ExternalCatalogException(INVALID_RESPONSE, status);
                        } catch (java.io.IOException ex) {
                            throw new ExternalCatalogException(TRANSPORT, status);
                        }
                    }));
        } catch (ResourceAccessException ex) {
            // No conservar URL, cabeceras, body ni causas que puedan incluir credenciales del proveedor.
            throw new ExternalCatalogException(TRANSPORT, null);
        } catch (RestClientException ex) {
            throw new ExternalCatalogException(INVALID_RESPONSE, null);
        }
    }

    private boolean containsCity(JsonNode body, String code) {
        if (body == null || body.isNull() || (body.isObject() && body.isEmpty()) || (body.isArray() && body.isEmpty())) return false;
        if (!body.isObject()) throw new ExternalCatalogException(INVALID_RESPONSE, 200);
        JsonNode cities = body.get("cities");
        if (cities == null || cities.isNull()) return false;
        if (!cities.isArray() || cities.size() > 100) throw new ExternalCatalogException(INVALID_RESPONSE, 200);
        boolean found = false;
        for (JsonNode city : cities) {
            if (!city.isObject() || !city.path("airportCode").isTextual() || city.path("airportCode").asText().isBlank()
                    || !city.path("name").isTextual() || city.path("name").asText().isBlank())
                throw new ExternalCatalogException(INVALID_RESPONSE, 200);
            found |= code.equals(city.path("airportCode").asText());
        }
        return found;
    }
}
````


### src/main/java/com/example/reservations/infrastructure/adapter/out/persistence

#### src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/IdentityAccessPersistenceAdapter.java — Nuevo

````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.application.port.out.IdentityAccess;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.util.*;
@Component
public final class IdentityAccessPersistenceAdapter implements IdentityAccess {
    private final JdbcTemplate jdbc;
    public IdentityAccessPersistenceAdapter(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    @Override public Optional<Long> findUser(String issuer, String subject) {
        return jdbc.query("SELECT usuario_id FROM identity_binding WHERE issuer=? AND subject=? AND enabled=true",
                (rs, row) -> rs.getLong(1), issuer, subject).stream().findFirst();
    }
    @Override public boolean canUsePassengers(long userId, Set<Long> passengerIds) {
        if (passengerIds.isEmpty() || passengerIds.size() > 9) return false;
        String slots = String.join(",", Collections.nCopies(passengerIds.size(), "?"));
        List<Object> args = new ArrayList<>(); args.add(userId); args.addAll(passengerIds);
        Long count = jdbc.queryForObject("SELECT count(*) FROM usuario_pasajero_permiso WHERE usuario_id=? AND pasajero_id IN (" + slots + ")", Long.class, args.toArray());
        return count != null && count == passengerIds.size();
    }
}
````

#### src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ReservaJpa.java — Modificado

````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import jakarta.persistence.*;
import java.util.*;
@Entity @Table(name = "reserva",
        uniqueConstraints = @UniqueConstraint(name = "uq_reserva_idempotency", columnNames = {"usuario_id", "idempotency_key"}))
public class ReservaJpa {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usuario_id", nullable = false) UsuarioJpa usuario;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "itinerario_id", nullable = false) ItinerarioJpa itinerario;
    // Sin cascadas: los pasajeros pertenecen al maestro y pueden estar en varias reservas.
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "reserva_pasajero", joinColumns = @JoinColumn(name = "reserva_id"),
            inverseJoinColumns = @JoinColumn(name = "pasajero_id"))
    Set<PasajeroJpa> pasajeros = new HashSet<>();
    @Column(name = "idempotency_key", nullable = false, length = 100, updatable = false) String idempotencyKey;
    @Column(nullable = false, length = 16) String estado;
    @Version @Column(nullable = false) Long version;
    protected ReservaJpa() {}
    public Long getId() { return id; }
    public UsuarioJpa getUsuario() { return usuario; }
    public ItinerarioJpa getItinerario() { return itinerario; }
    public Set<PasajeroJpa> getPasajeros() { return pasajeros; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getEstado() { return estado; }
    public Long getVersion() { return version; }
}
````

#### src/main/java/com/example/reservations/infrastructure/adapter/out/persistence/ReservationPersistenceAdapter.java — Modificado

````java
package com.example.reservations.infrastructure.adapter.out.persistence;
import com.example.reservations.domain.model.*;
import com.example.reservations.domain.exception.*;
import com.example.reservations.application.port.out.ReservationStore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.util.stream.Collectors;

@Component
public class ReservationPersistenceAdapter implements ReservationStore {
    private final ReservaRepository reservas;
    private final PersistenceMapper mapper;
    private final EntityManager em;
    private final ObjectMapper json;
    private final TransactionTemplate writes;
    private final TransactionTemplate reads;
    public ReservationPersistenceAdapter(ReservaRepository reservas, PersistenceMapper mapper, EntityManager em,
                                         ObjectMapper json, PlatformTransactionManager txManager) {
        this.reservas = reservas; this.mapper = mapper; this.em = em; this.json = json;
        writes = new TransactionTemplate(txManager);
        // El puerto es una unidad de trabajo completa; se captura también el fallo de commit.
        writes.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        reads = new TransactionTemplate(txManager);
        reads.setReadOnly(true);
    }
    @Override public Optional<Reserva> findById(Long id) {
        return reads.execute(status -> reservas.findDetailedById(id).map(mapper::toDomain));
    }
    @Override public Reserva saveWithEvent(Reserva candidate, long expectedVersion, ReservationEvent event) {
        validate(candidate, expectedVersion, event);
        try {
            return writes.execute(status -> write(candidate, expectedVersion, event));
        } catch (OptimisticLockingFailureException | OptimisticLockException ex) {
            throw new VersionConflictException();
        } catch (DataAccessException | jakarta.persistence.PersistenceException ex) {
            if (isIdempotencyConflict(ex)) throw new DuplicateReservationException();
            throw new com.example.reservations.domain.exception.PersistenceException(ex);
        }
    }
    private Reserva write(Reserva candidate, long expectedVersion, ReservationEvent event) {
        UsuarioJpa usuario = em.getReference(UsuarioJpa.class, candidate.usuario().id());
        ItinerarioJpa itinerario = em.getReference(ItinerarioJpa.class, candidate.itinerario().id());
        Set<PasajeroJpa> pasajeros = candidate.pasajeros().stream()
                .map(p -> em.getReference(PasajeroJpa.class, p.id())).collect(Collectors.toSet());
        ReservaJpa entity;
        if (expectedVersion == -1) {
            entity = mapper.newEntity(candidate, usuario, itinerario, pasajeros);
            entity = reservas.saveAndFlush(entity);
        } else {
            entity = reservas.findDetailedById(candidate.id())
                    .orElseThrow(() -> new ReservationNotFoundException(candidate.id()));
            if (entity.getVersion() != expectedVersion) throw new VersionConflictException();
            if (!entity.getIdempotencyKey().equals(candidate.idempotencyKey()))
                throw new IllegalArgumentException("La clave de idempotencia es inmutable");
            mapper.apply(candidate, entity, usuario, itinerario, pasajeros);
            reservas.flush();
        }
        Reserva persisted = mapper.toDomain(entity);
        if (persisted.version() != candidate.version())
            throw new IllegalArgumentException("La operación no representa un cambio de reserva");
        ReservationEvent savedEvent = event.withReservation(persisted);
        OutboxJpa outbox = new OutboxJpa();
        outbox.id = event.eventId(); outbox.reservaId = persisted.id(); outbox.reservaVersion = persisted.version();
        outbox.tipo = event.type().name(); outbox.occurredAt = event.occurredAt();
        try {
            outbox.payload = json.writeValueAsString(Map.of("eventId", savedEvent.eventId(), "type", savedEvent.type(),
                    "reservationId", persisted.id(), "reservationVersion", persisted.version(), "occurredAt", savedEvent.occurredAt()));
        } catch (JsonProcessingException ex) {
            throw new com.example.reservations.domain.exception.PersistenceException(ex);
        }
        em.persist(outbox);
        em.flush();
        em.createNativeQuery("INSERT INTO reservation_security_audit(event_id,actor_id,reserva_id,operation,previous_version,resulting_version,occurred_at) VALUES (:event,:actor,:reservation,:operation,:previous,:result,:at)")
                .setParameter("event", event.eventId()).setParameter("actor", event.actorId()).setParameter("reservation", persisted.id())
                .setParameter("operation", event.type().name()).setParameter("previous", expectedVersion)
                .setParameter("result", persisted.version()).setParameter("at", event.occurredAt()).executeUpdate();
        return persisted;
    }
    private void validate(Reserva candidate, long expectedVersion, ReservationEvent event) {
        Objects.requireNonNull(candidate); Objects.requireNonNull(event);
        if (!candidate.equals(event.reservation())) throw new IllegalArgumentException("Evento de otra reserva");
        if (expectedVersion == -1) {
            if (candidate.id() != null || candidate.version() != 0 || event.type() != ReservationEvent.Type.CREATED)
                throw new IllegalArgumentException("Alta inválida");
        } else {
            if (expectedVersion < 0 || candidate.id() == null || candidate.version() != Math.incrementExact(expectedVersion)
                    || event.type() == ReservationEvent.Type.CREATED)
                throw new IllegalArgumentException("Actualización inválida");
            boolean cancelled = candidate.estado() == Reserva.Estado.CANCELADA;
            if (cancelled != (event.type() == ReservationEvent.Type.CANCELLED))
                throw new IllegalArgumentException("Tipo de evento incompatible con el estado");
        }
    }
    private boolean isIdempotencyConflict(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && "uq_reserva_idempotency".equals(violation.getConstraintName())) return true;
        }
        return false;
    }
}
````


### src/main/java/com/example/reservations/infrastructure/config

#### src/main/java/com/example/reservations/infrastructure/config/OpenApiConfiguration.java — Modificado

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
        components.addSecuritySchemes("bearerAuth", new io.swagger.v3.oas.models.security.SecurityScheme()
                .type(io.swagger.v3.oas.models.security.SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
                .description("JWT firmado: iss, aud, exp y sub obligatorios. Scopes reservations:read para GET y reservations:write para escrituras. Identidad vinculada en PostgreSQL."));
        return new OpenAPI().openapi("3.0.3")
                .info(new Info().title("API de reservas de vuelos").version("1.3.0")
                        .description("API protegida por JWT y propiedad de reserva. UsuarioId debe coincidir con la identidad vinculada; listados restringidos al propietario. Pasajeros requieren permiso explícito. Idempotency-Key es única por usuario. DTOs propios, UTC, importes decimales, ETag/If-Match. Máximo 9 pasajeros y body 64 KiB por defecto. No-store en respuestas sensibles."))
                .addSecurityItem(new io.swagger.v3.oas.models.security.SecurityRequirement().addList("bearerAuth"))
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
            api.getPaths().values().forEach(item -> item.readOperations().forEach(operation -> {
                operation.getResponses().addApiResponse("401", error("Token ausente o inválido")
                        .addHeaderObject("WWW-Authenticate", new io.swagger.v3.oas.models.headers.Header().schema(new StringSchema().example("Bearer"))));
                operation.getResponses().addApiResponse("403", error("Scope insuficiente, identidad no vinculada o usuarioId incompatible"));
                operation.getResponses().addApiResponse("429", error("Cuota local o concurrencia excedida")
                        .addHeaderObject("Retry-After", new io.swagger.v3.oas.models.headers.Header().schema(new StringSchema().example("60"))));
                if (operation.getRequestBody() != null) operation.getResponses().addApiResponse("413", error("Cuerpo demasiado grande"));
                operation.getResponses().values().stream().filter(response -> response.get$ref() == null).forEach(response ->
                        response.addHeaderObject("X-Request-ID", new io.swagger.v3.oas.models.headers.Header().schema(new StringSchema().format("uuid"))));
            }));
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

#### src/main/java/com/example/reservations/infrastructure/config/ReservationConfiguration.java — Modificado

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
    com.example.reservations.application.service.AuthorizedReservationService reservationUseCases(ReservationStore store, BookingCatalog catalog,
                                           AirportCatalog airports, Clock clock, ActorProvider actors, IdentityAccess access, ReservationQueryPort queryPort) {
        return new com.example.reservations.application.service.AuthorizedReservationService(
                new ReservationService(store, catalog, airports, clock, () -> actors.currentUserId()),
                new com.example.reservations.application.service.ListReservationsService(queryPort), actors, access);
    }
}
````


### src/main/java/com/example/reservations/infrastructure/security

#### src/main/java/com/example/reservations/infrastructure/security/JwtActorProvider.java — Nuevo

````java
package com.example.reservations.infrastructure.security;
import com.example.reservations.application.port.out.*;
import com.example.reservations.application.exception.ForbiddenOperationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
@Component
public final class JwtActorProvider implements ActorProvider {
    private final IdentityAccess access;
    public JwtActorProvider(IdentityAccess access) { this.access = access; }
    @Override public long currentUserId() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || !(authentication.getPrincipal() instanceof Jwt jwt))
            throw new ForbiddenOperationException();
        return access.findUser(jwt.getIssuer().toString(), jwt.getSubject()).orElseThrow(ForbiddenOperationException::new);
    }
}
````

#### src/main/java/com/example/reservations/infrastructure/security/ProductionSecurityGuard.java — Nuevo

````java
package com.example.reservations.infrastructure.security;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
@Configuration(proxyBeanMethods = false) @Profile("prod")
public class ProductionSecurityGuard {
    @Bean org.springframework.beans.factory.SmartInitializingSingleton verifyRuntimeDatabasePrivileges(org.springframework.jdbc.core.JdbcTemplate jdbc) {
        return () -> {
            Boolean elevated = jdbc.queryForObject("SELECT rolsuper OR rolcreaterole OR rolcreatedb FROM pg_roles WHERE rolname=current_user", Boolean.class);
            Boolean canAlterAudit = jdbc.queryForObject("SELECT has_table_privilege(current_user, 'reservation_security_audit', 'UPDATE') OR has_table_privilege(current_user, 'reservation_security_audit', 'DELETE') OR has_table_privilege(current_user, 'reservation_security_audit', 'TRUNCATE') OR has_schema_privilege(current_user, current_schema(), 'CREATE')", Boolean.class);
            if (Boolean.TRUE.equals(elevated) || Boolean.TRUE.equals(canAlterAudit))
                throw new IllegalStateException("El rol de ejecución tiene privilegios excesivos");
        };
    }
    public ProductionSecurityGuard(Environment env, SecuritySettings security) {
        if (security.issuer().isBlank()) throw new IllegalStateException("Producción requiere identidad configurada");
        String url = env.getRequiredProperty("spring.datasource.url");
        if (!url.contains("sslmode=verify-full")) throw new IllegalStateException("PostgreSQL requiere TLS verify-full en producción");
        String password = env.getRequiredProperty("spring.datasource.password");
        if (password.isBlank() || password.equals("reservations_dev")) throw new IllegalStateException("No usar credenciales locales en producción");
        if (env.getRequiredProperty("spring.datasource.username").equals(env.getRequiredProperty("spring.flyway.user")))
            throw new IllegalStateException("Separar usuario de ejecución y migraciones");
        if (env.getProperty("reservations.airport-provider.enabled", Boolean.class, false)
                && !env.getRequiredProperty("reservations.airport-provider.base-url").startsWith("https://"))
            throw new IllegalStateException("Proveedor requiere HTTPS en producción");
        if (env.getProperty("reservations.airport-cache.redis-enabled", Boolean.class, false)
                && (!env.getProperty("spring.data.redis.ssl.enabled", Boolean.class, false)
                || env.getProperty("spring.data.redis.password", "").isBlank()))
            throw new IllegalStateException("Redis requiere TLS y credenciales en producción");
    }
}
````

#### src/main/java/com/example/reservations/infrastructure/security/RequestSafetyFilter.java — Nuevo

````java
package com.example.reservations.infrastructure.security;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import java.io.*;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.nio.charset.StandardCharsets;
import java.security.*;

/** Límites locales por identidad/IP y auditoría estructurada sin bodies, tokens ni query strings. */
public final class RequestSafetyFilter extends OncePerRequestFilter {
    private final SecuritySettings settings;
    private final SecurityProblems problems;
    private final Clock clock;
    private final Semaphore concurrent;
    private final boolean ingress;
    private final Map<String, Integer> counts = new HashMap<>();
    private long minute = -1;
    private static final org.slf4j.Logger AUDIT = org.slf4j.LoggerFactory.getLogger("security.audit");
    public RequestSafetyFilter(SecuritySettings settings, SecurityProblems problems, Clock clock) {
        this(settings, problems, clock, false);
    }
    public RequestSafetyFilter(SecuritySettings settings, SecurityProblems problems, Clock clock, boolean ingress) {
        this.ingress = ingress;
        this.settings = settings; this.problems = problems; this.clock = clock; concurrent = new Semaphore(settings.maxConcurrent());
    }
    @Override protected String getAlreadyFilteredAttributeName() { return getClass().getName() + "." + ingress; }
    private synchronized boolean allowed(String key) {
        long current = clock.millis() / 60000;
        if (current != minute) { counts.clear(); minute = current; }
        if (!counts.containsKey(key) && counts.size() >= 10000) return false;
        int count = counts.merge(key, 1, (old, one) -> Math.min(old + 1, settings.requestsPerMinute() + 1));
        return count <= settings.requestsPerMinute();
    }
    private String identity(HttpServletRequest request) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        String source = !ingress && auth != null && auth.getPrincipal() instanceof Jwt jwt
                ? jwt.getIssuer() + "|" + jwt.getSubject() : "anonymous|" + request.getRemoteAddr();
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String correlation = request.getAttribute("security.requestId") instanceof String existing ? existing : UUID.randomUUID().toString();
        request.setAttribute("security.requestId", correlation); response.setHeader("X-Request-ID", correlation);
        String actor = identity(request);
        boolean acquired = false;
        try {
            if (!allowed(actor) || !(acquired = concurrent.tryAcquire())) { problems.write(request, response, 429); return; }
            if (request.getContentLengthLong() > settings.maxBodyBytes()) { problems.write(request, response, 413); return; }
            if (Set.of("POST", "PUT", "PATCH").contains(request.getMethod())) {
                byte[] body = request.getInputStream().readNBytes(settings.maxBodyBytes() + 1);
                if (body.length > settings.maxBodyBytes()) { problems.write(request, response, 413); return; }
                chain.doFilter(new BufferedRequest(request, body), response);
            } else chain.doFilter(request, response);
        } finally {
            if (acquired) concurrent.release();
            String operation = Set.of("GET","HEAD","POST","PUT","DELETE","PATCH","OPTIONS").contains(request.getMethod()) ? request.getMethod() : "OTHER";
            String path = request.getRequestURI();
            String resource = path.matches("/api/v1/reservas/[1-9][0-9]{0,18}") ? path.substring(path.lastIndexOf('/')+1) : "collection-or-other";
            AUDIT.info("requestId={} stage={} actorRef={} operation={} resource={} status={}", correlation,
                    ingress ? "ingress" : "authenticated", actor, operation, resource, response.getStatus());
        }
    }
    private static final class BufferedRequest extends HttpServletRequestWrapper {
        private final byte[] bytes;
        BufferedRequest(HttpServletRequest request, byte[] bytes) { super(request); this.bytes = bytes; }
        @Override public ServletInputStream getInputStream() {
            var input = new ByteArrayInputStream(bytes);
            return new ServletInputStream() {
                @Override public int read() { return input.read(); }
                @Override public boolean isFinished() { return input.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException("Sólo MVC síncrono"); }
            };
        }
        @Override public BufferedReader getReader() { return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8)); }
    }
}
````

#### src/main/java/com/example/reservations/infrastructure/security/SecurityConfiguration.java — Nuevo

````java
package com.example.reservations.infrastructure.security;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SecuritySettings.class)
public class SecurityConfiguration {
    public static OAuth2TokenValidator<Jwt> claimsValidator(String issuer, String audience) {
        return new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer), jwt -> {
            boolean valid = jwt.getExpiresAt() != null && jwt.getSubject() != null && !jwt.getSubject().isBlank()
                    && jwt.getSubject().length() <= 255 && jwt.getAudience() != null && jwt.getAudience().contains(audience);
            return valid ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Token no válido", null));
        });
    }
    @Bean @ConditionalOnMissingBean(JwtDecoder.class)
    JwtDecoder reservationJwtDecoder(SecuritySettings settings) {
        if (settings.issuer().isBlank()) return token -> { throw new BadJwtException("Identidad no configurada"); };
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(settings.jwkSetUri()).build();
        decoder.setJwtValidator(claimsValidator(settings.issuer(), settings.audience()));
        return decoder;
    }
    @Bean SecurityFilterChain reservationSecurity(HttpSecurity http, SecuritySettings settings, ObjectMapper json, Environment environment) throws Exception {
        var problems = new SecurityProblems(json);
        boolean localDocumentation = environment.acceptsProfiles(Profiles.of("local & !prod"));
        String[] documentationPaths = {"/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html"};
        http.csrf(csrf -> csrf.disable()).sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable()).formLogin(form -> form.disable()).httpBasic(basic -> basic.disable())
                .logout(logout -> logout.disable())
                .authorizeHttpRequests(auth -> {
                    if (localDocumentation) {
                        auth.requestMatchers(HttpMethod.GET, documentationPaths).permitAll()
                                .requestMatchers(HttpMethod.HEAD, documentationPaths).permitAll();
                    }
                    auth
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html", "/actuator/**").hasAuthority("SCOPE_operations:read")
                        .requestMatchers(HttpMethod.GET, "/api/v1/reservas", "/api/v1/reservas/**").hasAuthority("SCOPE_reservations:read")
                        .requestMatchers(HttpMethod.HEAD, "/api/v1/reservas", "/api/v1/reservas/**").hasAuthority("SCOPE_reservations:read")
                        .requestMatchers(HttpMethod.POST, "/api/v1/reservas").hasAuthority("SCOPE_reservations:write")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/reservas/*").hasAuthority("SCOPE_reservations:write")
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/reservas/*").hasAuthority("SCOPE_reservations:write")
                        .anyRequest().denyAll();
                })
                .exceptionHandling(ex -> ex.authenticationEntryPoint((req,res,error) -> problems.write(req,res,401))
                        .accessDeniedHandler((req,res,error) -> problems.write(req,res,403)))
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> {}).authenticationEntryPoint((req,res,error) -> problems.write(req,res,401))
                        .accessDeniedHandler((req,res,error) -> problems.write(req,res,403)))
                .addFilterBefore(new RequestSafetyFilter(new SecuritySettings(settings.issuer(), settings.audience(), settings.jwkSetUri(),
                        Math.min(100000, settings.requestsPerMinute() * 5), settings.maxConcurrent(), settings.maxBodyBytes()), problems, Clock.systemUTC(), true),
                        BearerTokenAuthenticationFilter.class)
                .addFilterAfter(new RequestSafetyFilter(settings, problems, Clock.systemUTC()), BearerTokenAuthenticationFilter.class);
        return http.build();
    }
}
````

#### src/main/java/com/example/reservations/infrastructure/security/SecurityProblems.java — Nuevo

````java
package com.example.reservations.infrastructure.security;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.Map;
public final class SecurityProblems {
    private final ObjectMapper json;
    public SecurityProblems(ObjectMapper json) { this.json = json; }
    public void write(HttpServletRequest request, HttpServletResponse response, int status) throws IOException {
        Object correlation = request.getAttribute("security.requestId");
        if (correlation == null) correlation = java.util.UUID.randomUUID().toString();
        response.setHeader("X-Request-ID", correlation.toString());
        org.slf4j.LoggerFactory.getLogger("security.audit").info("requestId={} rejectedStatus={}", correlation, status);
        String code = switch (status) { case 401 -> "AUTENTICACION_REQUERIDA"; case 403 -> "OPERACION_NO_PERMITIDA";
            case 413 -> "SOLICITUD_DEMASIADO_GRANDE"; case 429 -> "LIMITE_EXCEDIDO"; default -> "SOLICITUD_INVALIDA"; };
        response.setStatus(status); response.setContentType("application/problem+json"); response.setHeader("Cache-Control", "no-store");
        if (status == 401) response.setHeader("WWW-Authenticate", "Bearer");
        if (status == 429) response.setHeader("Retry-After", "60");
        json.writeValue(response.getOutputStream(), Map.of("type", "urn:reservations:problem:" + code.toLowerCase(java.util.Locale.ROOT).replace('_','-'),
                "title", org.springframework.http.HttpStatus.valueOf(status).getReasonPhrase(), "status", status,
                "detail", "La solicitud no puede ser atendida.", "instance", request.getRequestURI(), "codigo", code));
    }
}
````

#### src/main/java/com/example/reservations/infrastructure/security/SecuritySettings.java — Nuevo

````java
package com.example.reservations.infrastructure.security;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
@ConfigurationProperties("reservations.security")
public record SecuritySettings(@DefaultValue("") String issuer, @DefaultValue("") String audience,
        @DefaultValue("") String jwkSetUri, @DefaultValue("120") int requestsPerMinute,
        @DefaultValue("64") int maxConcurrent, @DefaultValue("65536") int maxBodyBytes) {
    public SecuritySettings {
        if (requestsPerMinute < 1 || requestsPerMinute > 100000 || maxConcurrent < 1 || maxConcurrent > 1024 || maxBodyBytes < 1 || maxBodyBytes > 1048576)
            throw new IllegalArgumentException("Límites HTTP inválidos");
        boolean any = !issuer.isBlank() || !audience.isBlank() || !jwkSetUri.isBlank();
        if (any && (issuer.isBlank() || audience.isBlank() || jwkSetUri.isBlank()))
            throw new IllegalArgumentException("Configurar issuer, audience y jwk-set-uri juntos");
        if (any) { secureUri(issuer); secureUri(jwkSetUri); }
    }
    private static void secureUri(String value) {
        var uri = java.net.URI.create(value);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null)
            throw new IllegalArgumentException("OIDC requiere una URL HTTPS válida");
    }
}
````


### src/main/resources

#### src/main/resources/application-prod.properties — Nuevo

````properties
spring.datasource.url=${DB_URL}
spring.datasource.username=${DB_USER}
spring.datasource.password=${DB_PASSWORD}
spring.flyway.user=${DB_MIGRATION_USER}
spring.flyway.password=${DB_MIGRATION_PASSWORD}
server.forward-headers-strategy=none
# El TLS entrante termina aquí. No confiar ciegamente en X-Forwarded-* de clientes.
server.ssl.enabled=true
server.ssl.key-store=${TLS_KEYSTORE}
server.ssl.key-store-password=${TLS_KEYSTORE_PASSWORD}
server.ssl.key-store-type=PKCS12
springdoc.api-docs.enabled=${API_DOCS_ENABLED:false}
springdoc.swagger-ui.enabled=${API_DOCS_ENABLED:false}
````

#### src/main/resources/application.properties — Modificado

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
management.endpoint.health.show-details=never
# Sólo el IdP configurado puede emitir tokens; sin configuración se rechazan todos.
reservations.security.issuer=${OIDC_ISSUER:}
reservations.security.audience=${OIDC_AUDIENCE:}
reservations.security.jwk-set-uri=${OIDC_JWK_SET_URI:}
# No registrar parámetros SQL, bodies de proveedores ni snapshots de pasajeros.
logging.level.org.hibernate.engine.jdbc.spi.SqlExceptionHelper=OFF
logging.level.org.hibernate.orm.jdbc.bind=OFF
logging.level.org.springframework.web.filter.CommonsRequestLoggingFilter=OFF
reservations.airport-cache.redis-enabled=${AIRPORT_CACHE_REDIS_ENABLED:false}
````


### src/main/resources/db/migration

#### src/main/resources/db/migration/V3__identity_permissions_and_security_audit.sql — Nuevo

````sql
-- No se infiere identidad ni permisos a partir de reservas antiguas.
CREATE TABLE identity_binding (
    issuer VARCHAR(512) NOT NULL,
    subject VARCHAR(255) NOT NULL,
    usuario_id BIGINT NOT NULL REFERENCES usuario(id),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (issuer, subject)
);
CREATE INDEX idx_identity_binding_user ON identity_binding(usuario_id);
CREATE TABLE usuario_pasajero_permiso (
    usuario_id BIGINT NOT NULL REFERENCES usuario(id),
    pasajero_id BIGINT NOT NULL REFERENCES pasajero(id),
    PRIMARY KEY (usuario_id, pasajero_id)
);
ALTER TABLE reserva DROP CONSTRAINT uq_reserva_idempotency;
ALTER TABLE reserva ADD CONSTRAINT uq_reserva_idempotency UNIQUE (usuario_id, idempotency_key);
CREATE TABLE reservation_security_audit (
    event_id UUID PRIMARY KEY,
    actor_id BIGINT,
    reserva_id BIGINT NOT NULL,
    operation VARCHAR(16) NOT NULL,
    previous_version BIGINT NOT NULL,
    resulting_version BIGINT NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_security_audit_resource ON reservation_security_audit(reserva_id, occurred_at);
-- La outbox histórica contenía pasajeros. Minimizar también los eventos ya existentes.
UPDATE reservation_outbox SET payload = jsonb_build_object(
    'eventId', id, 'type', tipo, 'reservationId', reserva_id,
    'reservationVersion', reserva_version, 'occurredAt', occurred_at);
````


### src/test/java/com/example/reservations

#### src/test/java/com/example/reservations/ArchitectureTest.java — Modificado

````java
package com.example.reservations;
import com.tngtech.archunit.junit.*;
import com.tngtech.archunit.lang.ArchRule;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
@AnalyzeClasses(packages = "com.example.reservations", importOptions = com.tngtech.archunit.core.importer.ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {
    @ArchTest static final ArchRule security_stays_outside_core = noClasses().that().resideInAnyPackage("..domain..", "..application..")
            .should().dependOnClassesThat().resideInAnyPackage("org.springframework.security..", "..infrastructure.security..");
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

#### src/test/java/com/example/reservations/TestJwtConfiguration.java — Nuevo

````java
package com.example.reservations;
import com.example.reservations.infrastructure.security.SecurityConfiguration;
import com.nimbusds.jose.jwk.*;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.security.oauth2.jwt.*;
import java.security.*;
import java.security.interfaces.*;
import java.time.Instant;
import java.util.List;

/** Claves efímeras exclusivamente en tests. Nunca se empaqueta en el jar productivo. */
@TestConfiguration(proxyBeanMethods = false)
public class TestJwtConfiguration {
    public static final String ISSUER = "https://identity.example.test";
    public static final String AUDIENCE = "reservations-test";
    private static final KeyPair PAIR = pair();
    public static KeyPair pair() {
        try { var generator = KeyPairGenerator.getInstance("RSA"); generator.initialize(2048); return generator.generateKeyPair(); }
        catch (GeneralSecurityException ex) { throw new IllegalStateException(ex); }
    }
    @Bean @Primary public JwtDecoder testJwtDecoder() {
        var decoder = NimbusJwtDecoder.withPublicKey((RSAPublicKey) PAIR.getPublic()).build();
        decoder.setJwtValidator(SecurityConfiguration.claimsValidator(ISSUER, AUDIENCE));
        return decoder;
    }
    public static String token(String subject) { return token(subject, "reservations:read reservations:write operations:read", ISSUER, AUDIENCE, 3600, PAIR); }
    public static String tokenWith(String subject, String scopes, String issuer, String audience, long seconds) {
        return token(subject, scopes, issuer, audience, seconds, PAIR);
    }
    public static String token(String subject, String scopes, String issuer, String audience, long seconds, KeyPair key) {
        var rsa = new com.nimbusds.jose.jwk.RSAKey.Builder((RSAPublicKey) key.getPublic()).privateKey((RSAPrivateKey) key.getPrivate()).keyID("test-only").build();
        var encoder = new NimbusJwtEncoder((selector, context) -> selector.select(new JWKSet(rsa)));
        var claims = JwtClaimsSet.builder().issuer(issuer).subject(subject).audience(List.of(audience))
                .issuedAt(Instant.now().minusSeconds(600)).expiresAt(Instant.now().plusSeconds(seconds)).claim("scope", scopes).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(org.springframework.security.oauth2.jose.jws.SignatureAlgorithm.RS256).build(), claims)).getTokenValue();
    }
}
````


### src/test/java/com/example/reservations/application/service

#### src/test/java/com/example/reservations/application/service/AuthorizedReservationServiceTest.java — Nuevo

````java
package com.example.reservations.application.service;
import com.example.reservations.application.port.in.*;
import com.example.reservations.application.port.out.*;
import com.example.reservations.application.exception.ForbiddenOperationException;
import com.example.reservations.domain.exception.*;
import com.example.reservations.domain.model.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.example.reservations.TestFixtures.*;
class AuthorizedReservationServiceTest {
    ReservationUseCases core = mock(ReservationUseCases.class);
    ListReservationsUseCase list = mock(ListReservationsUseCase.class);
    IdentityAccess access = mock(IdentityAccess.class);
    AuthorizedReservationService service = new AuthorizedReservationService(core, list, () -> 2L, access);
    @Test void foreignResourceIsHiddenAndCannotBeModifiedOrCancelled() {
        when(core.find(1L)).thenReturn(persisted());
        assertThatThrownBy(() -> service.find(1L)).isInstanceOf(ReservationNotFoundException.class);
        assertThatThrownBy(() -> service.modify(1L,0,datos())).isInstanceOf(ReservationNotFoundException.class);
        assertThatThrownBy(() -> service.cancel(1L,0)).isInstanceOf(ReservationNotFoundException.class);
        verify(core, never()).modify(any(),anyLong(),any()); verify(core,never()).cancel(any(),anyLong());
    }
    @Test void userFromBodyCannotImpersonateAnotherUser() {
        assertThatThrownBy(() -> service.create(datos(), "key")).isInstanceOf(ForbiddenOperationException.class);
        verifyNoInteractions(core,access);
    }
    @Test void passengersRequireAnExplicitGrantBeforeAnyCreation() {
        var own = new DatosReserva(2L,1L,Set.of(1L));
        assertThatThrownBy(() -> service.create(own,"key")).isInstanceOf(ReferenceNotFoundException.class);
        verifyNoInteractions(core);
        when(access.canUsePassengers(2L, Set.of(1L))).thenReturn(true);
        service.create(own,"key"); verify(core).create(own,"key");
    }
    @Test void listingCannotEscapeOwnerFilterEvenWithoutAnExplicitFilter() {
        service.list(new ReservationQuery(null,null,20,null));
        verify(list).list(new ReservationQuery(2L,null,20,null));
        assertThatThrownBy(() -> service.list(new ReservationQuery(1L,null,20,null))).isInstanceOf(ForbiddenOperationException.class);
        verifyNoMoreInteractions(list);
    }
    @Test void ownerCanModifyButCannotReassignOwnership() {
        service = new AuthorizedReservationService(core,list,()->1L,access);
        when(core.find(1L)).thenReturn(persisted());
        when(access.canUsePassengers(1L,Set.of(1L))).thenReturn(true);
        service.modify(1L,0,datos()); service.cancel(1L,0);
        verify(core).modify(1L,0,datos()); verify(core).cancel(1L,0);
        assertThatThrownBy(() -> service.modify(1L,0,new DatosReserva(2L,1L,Set.of(1L)))).isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> persisted().modificar(new Usuario(2L),itinerario(),List.of(pasajero(1)))).isInstanceOf(DomainException.class);
    }
}
````


### src/test/java/com/example/reservations/infrastructure/adapter/in/rest

#### src/test/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationControllerTest.java — Modificado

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
        com.example.reservations.infrastructure.config.RestJsonConfiguration.class,
        com.example.reservations.infrastructure.security.SecurityConfiguration.class})
@org.springframework.security.test.context.support.WithMockUser(authorities = {"SCOPE_reservations:read", "SCOPE_reservations:write"})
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
        mvc.perform(patch("/api/v1/reservas/1")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        mvc.perform(get("/api/v1/no-existe")).andExpect(status().isForbidden())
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


### src/test/java/com/example/reservations/infrastructure/adapter/out/airport

#### src/test/java/com/example/reservations/infrastructure/adapter/out/airport/RestCityLookupClientTest.java — Modificado

````java
package com.example.reservations.infrastructure.adapter.out.airport;

import com.example.reservations.application.exception.ExternalCatalogException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import java.io.IOException;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class RestCityLookupClientTest {
    @Test void rejectsOversizedProviderBodyBeforeDeserializingIt() {
        server.expect(anything()).andRespond(withSuccess(" ".repeat(65537), MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                ex -> assertThat(ex.kind()).isEqualTo(INVALID_RESPONSE));
    }
    MockRestServiceServer server;
    RestCityLookupClient client;
    @BeforeEach void setup() {
        var builder = RestClient.builder().baseUrl("https://provider.example")
                .defaultHeader("X-API-Key", "test-secret");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new RestCityLookupClient(builder.build(), "/cities");
    }
    @AfterEach void verifyRequests() { server.verify(); }
    @Test void queriesRemoteAndMatchesTheActualCode() {
        server.expect(requestTo("https://provider.example/cities?airportCode=LIM"))
                .andExpect(method(HttpMethod.GET)).andExpect(header("X-API-Key", "test-secret"))
                .andRespond(withSuccess("{\"cities\":[{\"airportCode\":\"LIM\",\"name\":\"Lima\"}]}", MediaType.APPLICATION_JSON));
        assertThat(client.exists("LIM")).isTrue();
    }
    @ParameterizedTest @ValueSource(strings = {"", "null", "{}", "[]", "{\"cities\":null}", "{\"cities\":[]}",
            "{\"cities\":[{\"airportCode\":\"CUZ\",\"name\":\"Cusco\"}]}"})
    void successWithoutMatchingValuesMeansCityDoesNotExist(String body) {
        server.expect(anything()).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        assertThat(client.exists("LIM")).isFalse();
    }
    @ParameterizedTest @ValueSource(ints = {400, 401, 403, 404, 409, 429, 500, 502, 503})
    void distinguishesClientAndServerFailuresWithoutRetrying(int status) {
        server.expect(anything()).andRespond(withStatus(HttpStatusCode.valueOf(status)).body("secret provider diagnostic"));
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class, ex -> {
            assertThat(ex.kind()).isEqualTo(status < 500 ? CLIENT_ERROR : SERVER_ERROR);
            assertThat(ex.upstreamStatus()).isEqualTo(status);
            assertThat(ex.getMessage()).doesNotContain("secret", "test-secret");
            assertThat(ex.getCause()).isNull();
        });
    }
    @ParameterizedTest @ValueSource(strings = {"{", "{\"cities\":42}", "{\"cities\":[null]}",
            "{\"cities\":[{\"airportCode\":\"LIM\",\"name\":\"\"}]}"})
    void malformedResponseIsNotAnAbsentCity(String body) {
        server.expect(anything()).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                ex -> assertThat(ex.kind()).isEqualTo(INVALID_RESPONSE));
    }
    @ParameterizedTest @ValueSource(ints = {204, 301, 302})
    void rejectsUnexpectedStatus(int status) {
        server.expect(anything()).andRespond(withStatus(HttpStatusCode.valueOf(status)));
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                ex -> assertThat(ex.kind()).isEqualTo(INVALID_RESPONSE));
    }
    @Test void transportFailureIsDistinctAndNotRetried() {
        server.expect(anything()).andRespond(withException(new IOException("secret network diagnostic")));
        assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                ex -> assertThat(ex.kind()).isEqualTo(TRANSPORT));
    }
    @Test void rejectsMissingCodeBeforeTransport() {
        assertThatIllegalArgumentException().isThrownBy(() -> client.exists(" "));
        assertThatIllegalArgumentException().isThrownBy(() -> client.exists(null));
    }
}
````


### src/test/java/com/example/reservations/infrastructure/adapter/out/persistence

#### src/test/java/com/example/reservations/infrastructure/adapter/out/persistence/PostgresPersistenceIT.java — Modificado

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
                "logging.level.org.hibernate.engine.internal.StatisticalLoggingSessionEventListener=OFF", "reservations.security.requests-per-minute=10000"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@org.springframework.context.annotation.Import(com.example.reservations.TestJwtConfiguration.class)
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
    ReservationUseCases service;
    @Autowired com.example.reservations.application.port.out.AirportCatalog airports;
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
        assertThat(count("reservation_security_audit")).isEqualTo(3);
        assertThat(jdbc.queryForList("SELECT DISTINCT actor_id FROM reservation_security_audit", Long.class)).containsExactly(1L);
    }

    @Test void foreignAndMissingReservationsAreIndistinguishableAndCannotBeChanged() throws Exception {
        var created = post("owner-only");
        String location = created.getHeaders().getLocation().toString();
        String token = com.example.reservations.TestJwtConfiguration.token("user-2");
        var foreign = request(org.springframework.http.HttpMethod.GET, location, null, "Authorization", "Bearer " + token);
        var missing = request(org.springframework.http.HttpMethod.GET, "/api/v1/reservas/999999", null, "Authorization", "Bearer " + token);
        assertThat(foreign.getStatusCode().value()).isEqualTo(404);
        assertThat(missing.getStatusCode().value()).isEqualTo(404);
        assertThat(json.readTree(foreign.getBody()).path("detail")).isEqualTo(json.readTree(missing.getBody()).path("detail"));
        var headers = new org.springframework.http.HttpHeaders(); headers.setBearerAuth(token);
        headers.set("If-Match", created.getHeaders().getETag()); headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        var update = http.exchange(location, org.springframework.http.HttpMethod.PUT,
                new org.springframework.http.HttpEntity<>("{\"itinerarioId\":\"2\",\"pasajeroIds\":[\"1\"]}", headers), String.class);
        assertThat(update.getStatusCode().value()).isEqualTo(404);
        assertThat(http.exchange(location, org.springframework.http.HttpMethod.DELETE, new org.springframework.http.HttpEntity<>(headers), String.class)
                .getStatusCode().value()).isEqualTo(404);
        assertThat(count("reservation_outbox")).isEqualTo(1);
        assertThat(service.find(1L).estado()).isEqualTo(Reserva.Estado.ACTIVA);
    }

    @Test void identityPassengerGrantsAndIdempotencyAreScopedToUser() throws Exception {
        post("same-key");
        var headers = new org.springframework.http.HttpHeaders();
        headers.setBearerAuth(com.example.reservations.TestJwtConfiguration.token("user-2"));
        headers.set("Idempotency-Key", "same-key"); headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        String own = "{\"usuarioId\":\"2\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}";
        assertThat(http.exchange("/api/v1/reservas", org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(own.replace("\"usuarioId\":\"2\"", "\"usuarioId\":\"1\""), headers), String.class)
                .getStatusCode().value()).isEqualTo(403);
        assertThat(http.exchange("/api/v1/reservas", org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(own, headers), String.class).getStatusCode().value()).isEqualTo(404);
        jdbc.execute("INSERT INTO usuario_pasajero_permiso VALUES (2,1)");
        assertThat(http.exchange("/api/v1/reservas", org.springframework.http.HttpMethod.POST,
                new org.springframework.http.HttpEntity<>(own, headers), String.class).getStatusCode().value()).isEqualTo(201);
        var page = request(org.springframework.http.HttpMethod.GET, "/api/v1/reservas", null, "Authorization", "Bearer " + com.example.reservations.TestJwtConfiguration.token("user-2"));
        var items = json.readTree(page.getBody()).path("items");
        assertThat(items.size()).isEqualTo(1); assertThat(items.get(0).path("usuario").path("id").asText()).isEqualTo("2");
        assertThat(request(org.springframework.http.HttpMethod.GET, "/api/v1/reservas?usuarioId=1", null, "Authorization", "Bearer " + com.example.reservations.TestJwtConfiguration.token("user-2"))
                .getStatusCode().value()).isEqualTo(403);
        assertThat(request(org.springframework.http.HttpMethod.GET, "/api/v1/reservas", null, "Authorization", "Bearer " + com.example.reservations.TestJwtConfiguration.token("not-linked"))
                .getStatusCode().value()).isEqualTo(403);
        jdbc.execute("UPDATE identity_binding SET enabled=false WHERE subject='user-2'");
        assertThat(request(org.springframework.http.HttpMethod.GET, "/api/v1/reservas", null, "Authorization", "Bearer " + com.example.reservations.TestJwtConfiguration.token("user-2"))
                .getStatusCode().value()).isEqualTo(403);
    }

    @Test void auditFailureRollsBackTheReservationAndOutboxTogether() {
        Reserva first = create("audit-first");
        UUID eventId = jdbc.queryForObject("SELECT event_id FROM reservation_security_audit", UUID.class);
        jdbc.execute("DELETE FROM reservation_outbox");
        var next = Reserva.crear(first.usuario(),first.itinerario(),first.pasajeros(),"audit-second");
        assertThatThrownBy(() -> store.saveWithEvent(next,-1,new ReservationEvent(eventId,ReservationEvent.Type.CREATED,next,NOW)))
                .isInstanceOf(PersistenceException.class);
        assertThat(count("reserva")).isEqualTo(1);
        assertThat(count("reservation_outbox")).isZero();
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
        // Las pruebas históricas de persistencia usan el núcleo directamente; HTTP usa los beans autorizados reales.
        service = new com.example.reservations.application.service.ReservationService(store, catalog, airports, java.time.Clock.systemUTC());
        http.getRestTemplate().setInterceptors(List.of((request, body, execution) -> {
            if (!request.getHeaders().containsKey("Authorization")) request.getHeaders().setBearerAuth(com.example.reservations.TestJwtConfiguration.token("user-1"));
            return execution.execute(request, body);
        }));
        // Sólo se modifica el esquema aleatorio creado por esta suite, nunca el esquema público.
        jdbc.execute("TRUNCATE reservation_security_audit, reservation_outbox, reserva_pasajero, reserva, itinerario_segmento, itinerario, segmento, pasajero, usuario RESTART IDENTITY CASCADE");
        jdbc.execute("INSERT INTO usuario DEFAULT VALUES");
        jdbc.execute("INSERT INTO usuario DEFAULT VALUES");
        jdbc.update("INSERT INTO identity_binding(issuer,subject,usuario_id) VALUES (?, 'user-1',1),(?, 'user-2',2)",
                com.example.reservations.TestJwtConfiguration.ISSUER, com.example.reservations.TestJwtConfiguration.ISSUER);
        jdbc.execute("INSERT INTO pasajero(nombre,apellido,fecha_nacimiento) VALUES ('Ana','Pérez','1990-01-01'),('Luis','Díaz','1988-02-02')");
        jdbc.execute("INSERT INTO usuario_pasajero_permiso VALUES (1,1),(1,2)");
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
        assertThat(jdbc.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE success AND version IN ('1','2','3')", Long.class)).isEqualTo(3);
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
        var event = json.readTree(payload);
        assertThat(event.path("reservationId").asLong()).isEqualTo(saved.id());
        assertThat(event.path("type").asText()).isEqualTo("CREATED");
        assertThat(payload).doesNotContain("pasajeros", "nombre", "apellido", "fechaNacimiento", "idempotencyKey");
        assertThat(count("reservation_security_audit")).isEqualTo(1);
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


### src/test/java/com/example/reservations/infrastructure/config

#### src/test/java/com/example/reservations/infrastructure/config/ReservationConfigurationTest.java — Modificado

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
            .withBean(ActorProvider.class, () -> () -> 1L)
            .withBean(IdentityAccess.class, () -> mock(IdentityAccess.class))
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


### src/test/java/com/example/reservations/infrastructure/security

#### src/test/java/com/example/reservations/infrastructure/security/SecurityHttpTest.java — Nuevo

````java
package com.example.reservations.infrastructure.security;
import com.example.reservations.TestJwtConfiguration;
import com.example.reservations.application.port.in.*;
import com.example.reservations.infrastructure.adapter.in.rest.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.MediaType;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.mockito.Mockito.*;
import static com.example.reservations.TestJwtConfiguration.*;
import static com.example.reservations.TestFixtures.*;
@WebMvcTest(ReservationController.class)
@Import({SecurityConfiguration.class, TestJwtConfiguration.class, ReservationHttpMapper.class, ReservationEtags.class})
class SecurityHttpTest {
    @Autowired MockMvc mvc;
    @MockitoBean ReservationUseCases reservations;
    @MockitoBean ListReservationsUseCase listing;
    @Test void anonymousInvalidAndExpiredTokensCannotReachUseCases() throws Exception {
        mvc.perform(get("/api/v1/reservas/1")).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate","Bearer")).andExpect(header().string("Cache-Control","no-store"));
        for (String invalid : new String[]{"not-a-token",
                token("one","reservations:read",ISSUER,AUDIENCE,-300,pair()),
                token("one","reservations:read",ISSUER,AUDIENCE,3600,pair())}) {
            mvc.perform(get("/api/v1/reservas/1").header("Authorization","Bearer " + invalid))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.codigo").value("AUTENTICACION_REQUERIDA"));
        }
        verifyNoInteractions(reservations,listing);
    }
    @Test void signedTokenAllowsOnlyItsScopes() throws Exception {
        when(reservations.find(1L)).thenReturn(persisted());
        mvc.perform(get("/api/v1/reservas/1").header("Authorization","Bearer " + token("one"))).andExpect(status().isOk());
        String noScopes = TestJwtConfiguration.tokenWith("one", "", ISSUER,AUDIENCE,3600);
        mvc.perform(get("/api/v1/reservas/1").header("Authorization","Bearer " + noScopes)).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/metrics").header("Authorization","Bearer " + noScopes)).andExpect(status().isForbidden());
        verify(reservations,times(1)).find(1L);
    }
    @Test void wrongIssuerAudienceAndExpiryAreRejectedEvenWithCorrectSignature() throws Exception {
        for (String jwt : new String[]{TestJwtConfiguration.tokenWith("one","reservations:read","https://other.example",AUDIENCE,3600),
                TestJwtConfiguration.tokenWith("one","reservations:read",ISSUER,"other",3600),
                TestJwtConfiguration.tokenWith("one","reservations:read",ISSUER,AUDIENCE,-300)}) {
            mvc.perform(get("/api/v1/reservas/1").header("Authorization","Bearer " + jwt)).andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(reservations,listing);
    }
    @Test void oversizedBodiesAreRejectedBeforeController() throws Exception {
        mvc.perform(post("/api/v1/reservas").header("Authorization","Bearer " + token("one"))
                .contentType(MediaType.APPLICATION_JSON).content("x".repeat(65537))).andExpect(status().isPayloadTooLarge());
        verifyNoInteractions(reservations,listing);
    }
}
````

#### src/test/java/com/example/reservations/infrastructure/security/SecurityPolicyTest.java — Nuevo

````java
package com.example.reservations.infrastructure.security;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.mock.env.MockEnvironment;
import java.time.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class SecurityPolicyTest {
    @Test void requestQuotaAndBodySizeFailBeforeDispatchWithoutReflectingCredentials() throws Exception {
        var settings = new SecuritySettings("","","",2,1,20);
        var filter = new RequestSafetyFilter(settings,new SecurityProblems(new ObjectMapper()),Clock.fixed(Instant.EPOCH,ZoneOffset.UTC));
        var calls = new AtomicInteger();
        for (int i=0;i<3;i++) {
            var req = new MockHttpServletRequest("GET","/api/v1/reservas");
            req.addHeader("Authorization","Bearer SECRET");
            var res = new MockHttpServletResponse();
            filter.doFilter(req,res,(r,s)->calls.incrementAndGet());
            assertThat(res.getStatus()).isEqualTo(i < 2 ? 200 : 429);
            assertThat(res.getContentAsString()).doesNotContain("SECRET");
        }
        assertThat(calls.get()).isEqualTo(2);
        var bodyFilter = new RequestSafetyFilter(settings,new SecurityProblems(new ObjectMapper()),Clock.systemUTC());
        var req = new MockHttpServletRequest("POST","/api/v1/reservas"); req.setContent(new byte[21]);
        var res = new MockHttpServletResponse(); bodyFilter.doFilter(req,res,(r,s)->{ throw new AssertionError("body bypass"); });
        assertThat(res.getStatus()).isEqualTo(413);
    }
    @Test void validatorRequiresExpirationSubjectAndAudience() {
        var validator = SecurityConfiguration.claimsValidator("https://issuer.example", "api");
        var base = Jwt.withTokenValue("test-only").header("alg","RS256").issuer("https://issuer.example");
        assertThat(validator.validate(base.subject("one").audience(List.of("api")).build()).hasErrors()).isTrue();
        var noAudience = Jwt.withTokenValue("test-only").header("alg","RS256").issuer("https://issuer.example")
                .subject("one").expiresAt(Instant.now().plusSeconds(300)).build();
        assertThat(validator.validate(noAudience).hasErrors()).isTrue();
    }
    @Test void oidcMustBeCompleteAndUseHttpsAndUnconfiguredDecoderRejectsEverything() {
        assertThatIllegalArgumentException().isThrownBy(() -> new SecuritySettings("https://issuer.example","","",1,1,1));
        assertThatIllegalArgumentException().isThrownBy(() -> new SecuritySettings("http://issuer.example","api","https://issuer.example/keys",1,1,1));
        var decoder = new SecurityConfiguration().reservationJwtDecoder(new SecuritySettings("","","",1,1,1));
        assertThatThrownBy(() -> decoder.decode("anything")).isInstanceOf(org.springframework.security.oauth2.jwt.BadJwtException.class);
    }
    @Test void productionRejectsDevelopmentSecretsAndUnencryptedConnections() {
        var security = new SecuritySettings("https://issuer.example","api","https://issuer.example/keys",1,1,1);
        var env = new MockEnvironment().withProperty("spring.datasource.url","jdbc:postgresql://db/reservations")
                .withProperty("spring.datasource.username","runtime").withProperty("spring.datasource.password","test-only")
                .withProperty("spring.flyway.user","migration");
        assertThatIllegalStateException().isThrownBy(() -> new ProductionSecurityGuard(env,security));
        env.setProperty("spring.datasource.url","jdbc:postgresql://db/reservations?sslmode=verify-full");
        env.setProperty("spring.datasource.password","reservations_dev");
        assertThatIllegalStateException().isThrownBy(() -> new ProductionSecurityGuard(env,security));
        env.setProperty("spring.datasource.password","test-only");
        assertThatCode(() -> new ProductionSecurityGuard(env,security)).doesNotThrowAnyException();
        env.setProperty("reservations.airport-cache.redis-enabled","true");
        assertThatIllegalStateException().isThrownBy(() -> new ProductionSecurityGuard(env,security));
    }
    @Test void productionRejectsRuntimeRolesThatCanAlterAudit() {
        var jdbc = org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);
        org.mockito.Mockito.when(jdbc.queryForObject(org.mockito.ArgumentMatchers.contains("rolsuper"),org.mockito.ArgumentMatchers.eq(Boolean.class))).thenReturn(false);
        org.mockito.Mockito.when(jdbc.queryForObject(org.mockito.ArgumentMatchers.contains("has_table_privilege"),org.mockito.ArgumentMatchers.eq(Boolean.class))).thenReturn(true);
        var env = new MockEnvironment().withProperty("spring.datasource.url","jdbc:postgresql://db/reservations?sslmode=verify-full")
                .withProperty("spring.datasource.username","runtime").withProperty("spring.datasource.password","test-only").withProperty("spring.flyway.user","migration");
        var guard = new ProductionSecurityGuard(env,new SecuritySettings("https://issuer.example","api","https://issuer.example/keys",1,1,1));
        assertThatIllegalStateException().isThrownBy(() -> guard.verifyRuntimeDatabasePrivileges(jdbc).afterSingletonsInstantiated());
    }
}
````


## Corrección posterior: Swagger en perfil local

El perfil `local` permite abrir documentación sin JWT; `prod` prevalece y conserva la restricción. Las reservas siguen protegidas. Las cifras de validación de la entrega original anteriores corresponden a esa entrega. Ver README para iniciar el perfil local.

### src/main/resources/application-local.properties

````properties
# Perfil explícito de desarrollo: documentación pública, reservas autenticadas.
# Evita exponer el servidor local a otras máquinas.
server.address=127.0.0.1
springdoc.api-docs.enabled=true
springdoc.swagger-ui.enabled=true
````

### src/test/java/com/example/reservations/infrastructure/security/LocalDocumentationSecurityTest.java

````java
package com.example.reservations.infrastructure.security;

import com.example.reservations.TestJwtConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(LocalDocumentationSecurityTest.DocumentationProbe.class)
@Import({SecurityConfiguration.class, TestJwtConfiguration.class, LocalDocumentationSecurityTest.DocumentationProbe.class})
@ActiveProfiles("local")
class LocalDocumentationSecurityTest {
    @Autowired MockMvc mvc;
    @Test void documentationIsPublicOnlyForReads() throws Exception {
        for (String path : paths()) {
            mvc.perform(get(path)).andExpect(status().isOk());
            mvc.perform(head(path)).andExpect(status().isOk());
            mvc.perform(post(path)).andExpect(status().isUnauthorized());
        }
    }
    @Test void reservationsAndMetricsStillRequireAuthentication() throws Exception {
        for (String path : new String[]{"/api/v1/reservas", "/api/v1/reservas/1", "/actuator/metrics"})
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/reservas")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/v1/reservas/1")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/v1/reservas/1")).andExpect(status().isUnauthorized());
    }
    static String[] paths() {
        return new String[]{"/swagger-ui.html", "/swagger-ui/index.html", "/swagger-ui/swagger-ui.css",
                "/v3/api-docs", "/v3/api-docs/swagger-config", "/v3/api-docs.yaml"};
    }
    // Aísla las reglas de acceso de la generación de documentación, cubierta por integración.
    @RestController
    static class DocumentationProbe {
        @GetMapping({"/swagger-ui.html", "/swagger-ui/index.html", "/swagger-ui/swagger-ui.css",
                "/v3/api-docs", "/v3/api-docs/swagger-config", "/v3/api-docs.yaml"})
        String document() { return "documentation"; }
    }
}
````

### src/test/java/com/example/reservations/infrastructure/security/ProductionDocumentationSecurityTest.java

````java
package com.example.reservations.infrastructure.security;

import com.example.reservations.TestJwtConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(LocalDocumentationSecurityTest.DocumentationProbe.class)
@Import({SecurityConfiguration.class, TestJwtConfiguration.class, LocalDocumentationSecurityTest.DocumentationProbe.class})
@ActiveProfiles({"local", "prod"})
class ProductionDocumentationSecurityTest {
    @Autowired MockMvc mvc;
    @Test void productionOverridesLocalDocumentationException() throws Exception {
        for (String path : LocalDocumentationSecurityTest.paths()) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).header("Authorization", "Bearer " + TestJwtConfiguration.token("operator")))
                    .andExpect(status().isOk());
        }
    }
}
````

Verificación de la corrección de Swagger: 15 pruebas de seguridad y arquitectura aprobadas, sin fallos, errores ni omisiones (`.tools/swagger-local-verified.log`). Se comprobó documentación pública en local, restricción con prod activo y autenticación de reservas.
