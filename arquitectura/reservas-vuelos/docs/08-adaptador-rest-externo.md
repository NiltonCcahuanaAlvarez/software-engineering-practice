# 08 — Adaptador REST externo de ciudades

Implementación en Java 21 / Spring Boot 3.5.16. **No hay un proveedor seleccionado y no se hicieron solicitudes a APIs externas reales.** El proveedor remoto está desactivado por defecto. No se inventan credenciales ni un contrato definitivo.

## Qué quedó implementado

- Se conserva el puerto existente `application.port.out.AirportCatalog` y su firma `boolean exists(String airportCode)`. El repositorio real no contiene AirportCatalogPort ni CachingAirportCatalog; se añade un decorador que consulta primero el remoto.
- `CityLookupClient` es la interfaz interna del adaptador. `RestCityLookupClient` implementa el contrato provisional mediante Spring RestClient. El dominio y los casos de uso no importan HTTP ni los DTOs del proveedor.
- `RemoteFirstAirportCatalog` implementa el puerto existente. Consulta la API, actualiza la caché con resultados positivos o negativos y sólo consulta la caché como respaldo técnico.
- `CityLookupCache` es local a cada instancia, sincronizada, acotada por capacidad y con TTL configurable. No extiende el TTL al leer ni al fallar. No sirve entradas vencidas. Un reinicio vacía la caché.
- Se admite una cabecera configurable con API key o valor `Bearer ...`. No se configura ningún timeout de conexión o lectura. Apache HttpClient tiene los reintentos automáticos y las redirecciones deshabilitados; no hay reintentos en la aplicación.
- Un semáforo limita las llamadas simultáneas sin esperar un permiso. Ante saturación no se inicia otra petición remota: se usa caché vigente o se falla explícitamente.
- El POST de reservas ya valida origen y destino de todos los segmentos mediante AirportCatalog antes de persistir. Al habilitar el proveedor, esa validación usa el nuevo adaptador. PUT conserva la misma validación. GET, listado y cancelación no consultan el catálogo externo.
- Un fallo del proveedor sin respaldo utilizable se convierte en ProblemDetail 503 `CATALOGO_NO_DISPONIBLE`; no se confunde con una ciudad inexistente ni se expone la respuesta interna del proveedor.

## Contrato de ejemplo, sujeto a sustitución

Consulta sin efectos laterales:

```http
GET /cities?airportCode=LIM
Accept: application/json
X-API-Key: <valor suministrado por configuración>
```

Respuesta de ejemplo:

```json
{"cities":[{"airportCode":"LIM","name":"Lima"}]}
```

`/cities`, `airportCode`, `cities`, `name` y `X-API-Key` son decisiones provisionales de esta simulación, **no datos de un proveedor real**. La URL base es obligatoria al habilitar el adaptador y no tiene valor por defecto. Los códigos de los segmentos actuales identifican aeropuertos; el ejemplo busca la ciudad asociada a ese código. No supone que un código de ciudad y uno de aeropuerto sean equivalentes. Cuando se elija el proveedor, ajustar esa traducción dentro del adaptador, sin cambiar el puerto del núcleo.

El POST mencionado en la tarea es `POST /api/v1/reservas`. Su validación usa una consulta GET al catálogo provisional. No se agrega un POST de pagos, confirmación o reserva hacia un proveedor desconocido.

## Política de respuestas y fallos

| Respuesta del proveedor | Resultado | Uso de caché |
| --- | --- | --- |
| 200 con una ciudad válida cuyo airportCode coincide | Existe | Actualiza con true |
| 200 sin body, null, objeto/array vacío, cities ausente/null/vacío o sin coincidencia | No existe; POST de reservas devuelve 400 | Reemplaza la entrada con false; no rescata un true anterior |
| 200 con JSON mal formado, cities de tipo incorrecto o elementos sin código/nombre válidos | INVALID_RESPONSE; HTTP local 503 | No |
| Cualquier 4xx, incluidos 401/403/404/429 | CLIENT_ERROR con status original; HTTP local 503 | No |
| Cualquier 5xx | SERVER_ERROR con status original | Sí, sólo entrada vigente; sin ella HTTP local 503 |
| Error de transporte | TRANSPORT | Sí, sólo entrada vigente; sin ella HTTP local 503 |
| Otro estado, como 204 o 3xx | INVALID_RESPONSE | No; no sigue redirecciones |
| Límite de llamadas simultáneas alcanzado | SATURATED | Sí, sin iniciar otra llamada; sin entrada HTTP local 503 |

Un 4xx del proveedor no implica que el consumidor de reservas envió una solicitud incorrecta. Por ejemplo, 401 puede indicar credenciales técnicas incorrectas. Se distingue de 5xx mediante `ExternalCatalogException.Kind` y `upstreamStatus`, aunque ambos pueden traducirse al mismo 503 público. En el endpoint de búsqueda provisional, 404 puede indicar una ruta incorrecta; sólo el 200 sin resultados confirma ausencia. Esta política debe contrastarse con la documentación del proveedor elegido.

## Configuración

Con el valor por defecto `reservations.airport-provider.enabled=false`, se mantiene el catálogo local de desarrollo configurado por `AIRPORT_CODES`. También puede activarse mediante `AIRPORT_PROVIDER_ENABLED=true`, pero debe suministrarse antes la configuración real que falta.

| Propiedad | Valor por defecto / requisito |
| --- | --- |
| reservations.airport-provider.enabled | false |
| reservations.airport-provider.base-url | Sin valor; URL pendiente, obligatoria si se habilita |
| reservations.airport-provider.cities-path | /cities, provisional |
| reservations.airport-provider.auth-header | X-API-Key, provisional; Authorization para Bearer |
| reservations.airport-provider.auth-value | Sin valor; API key o `Bearer <token>` suministrado externamente |
| reservations.airport-provider.max-concurrent | 8 llamadas en curso por instancia |
| reservations.airport-provider.cache-ttl | PT5M |
| reservations.airport-provider.cache-capacity | 10000 códigos por instancia |

Configurar estas propiedades mediante la configuración externa de Spring Boot. No guardar credenciales en el repositorio. No existen propiedades de timeout ni retry en esta implementación. La validación de configuración rechaza URLs con credenciales embebidas, query o fragmento, cabeceras inválidas y límites no positivos.

**Límite operativo:** no configurar timeouts no significa que los defaults de la biblioteca, el sistema operativo o la red desaparezcan. El proyecto no establece ninguno. Una llamada admitida que no responde puede retener un hilo y un permiso durante un tiempo no controlado por la aplicación. El límite de concurrencia contiene el impacto y las demás solicitudes pueden utilizar caché vigente, pero no garantiza la finalización de esas llamadas ni la disponibilidad de nuevas reservas sin datos previamente validados. La caché tampoco garantiza frescura durante su TTL. Estas limitaciones siguen abiertas mientras se mantengan las restricciones actuales.

## Pendiente para conectar una API real

1. Proveedor, documentación, URL base y ruta exacta; entornos de pruebas y producción.
2. Si se consulta por aeropuerto, ciudad, IATA/ICAO u otro identificador, y la relación entre ellos.
3. Método HTTP, parámetros, estructura de respuesta, paginación y reglas para respuestas vacías.
4. Autenticación, nombre de header, formato del token y cómo se suministra/rota. La obtención o renovación automática de tokens no está implementada.
5. Semántica de cada 4xx/5xx, particularmente 404 y 429, y sus cuotas de concurrencia.
6. TTL aceptable para entradas positivas/negativas, capacidad por instancia y tolerancia a datos antiguos.
7. Política futura para llamadas colgadas; no se introdujeron timeouts o reintentos indirectos.
8. Contratos y puertos específicos para disponibilidad, precios, confirmación de vuelos o pagos. Esas operaciones no se implementaron sin requisitos del proveedor.

## Verificación

Resultado del 2 de noviembre de 2026: `docker-dev.ps1 Test -MavenRepository .tools/repository` terminó con **BUILD SUCCESS**. Se ejecutaron 112 pruebas unitarias/de arquitectura y 17 de integración con PostgreSQL en Docker, sin fallos, errores ni omisiones. Incluye la regresión del contrato OpenAPI público. No se contactó un proveedor externo real.

```powershell
# Unitarias, simulaciones HTTP y reglas ArchUnit; no necesita PostgreSQL
.\mvnw.cmd clean verify

# Además: regresión de persistencia/API con PostgreSQL local en Docker Desktop
.\scripts\docker-dev.ps1 Test
```

MockRestServiceServer intercepta las solicitudes de las pruebas de cliente; las URLs con dominio `.example` nunca se contactan. Una prueba de configuración utiliza exclusivamente un servidor HTTP simulado en `127.0.0.1`, con puerto aleatorio, para verificar la cabecera Bearer, un único intento ante 503 y que no se siguen redirects. Los plazos usados para coordinar hilos en tests son límites de las pruebas, no timeouts del cliente productivo.

Las pruebas de POST combinan controller, caso de uso real y adaptador remoto simulado, con persistencia mockeada. Verifican que un 200 vacío invalide una entrada positiva anterior, que no haya escrituras ante ciudad inexistente o fallo sin caché y que una caída permita crear usando entradas vigentes después de intentar consultar la API.

El manejo por estado se implementa con `RestClient.exchange`, que permite inspeccionar explícitamente la respuesta: [documentación oficial de Spring](https://docs.spring.io/spring-framework/reference/integration/rest-clients.html). Las simulaciones usan [MockRestServiceServer de Spring](https://docs.spring.io/spring-framework/reference/testing/spring-mvc-test-client.html).

## Archivos nuevos y modificados

El inventario y el contenido íntegro aparecen a continuación. No se modifican el dominio, las firmas de los puertos existentes, las migraciones ni el contrato público OpenAPI. Su respuesta `default` ya contempla errores de indisponibilidad con ProblemDetail.

Documento nuevo: `docs/08-adaptador-rest-externo.md`.

### Configuracion y documentacion
- Modificado: `pom.xml`
- Modificado: `README.md`
- Modificado: `src/main/resources/application.properties`

### Principal: com.example.reservations.application.exception
- Nuevo: `src/main/java/com/example/reservations/application/exception/ExternalCatalogException.java`

### Principal: com.example.reservations.infrastructure.adapter.in.rest
- Modificado: `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationExceptionHandler.java`

### Principal: com.example.reservations.infrastructure.adapter.out.airport
- Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/airport/CityLookupClient.java`
- Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/airport/RestCityLookupClient.java`
- Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/airport/CityLookupCache.java`
- Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/airport/RemoteFirstAirportCatalog.java`

### Principal: com.example.reservations.infrastructure.config
- Nuevo: `src/main/java/com/example/reservations/infrastructure/config/AirportProviderProperties.java`
- Nuevo: `src/main/java/com/example/reservations/infrastructure/config/AirportProviderConfiguration.java`
- Modificado: `src/main/java/com/example/reservations/infrastructure/config/ReservationConfiguration.java`

### Pruebas: com.example.reservations.infrastructure.adapter.in.rest
- Nuevo: `src/test/java/com/example/reservations/infrastructure/adapter/in/rest/ExternalCityValidationTest.java`

### Pruebas: com.example.reservations.infrastructure.adapter.out.airport
- Nuevo: `src/test/java/com/example/reservations/infrastructure/adapter/out/airport/RestCityLookupClientTest.java`
- Nuevo: `src/test/java/com/example/reservations/infrastructure/adapter/out/airport/RemoteFirstAirportCatalogTest.java`

### Pruebas: com.example.reservations.infrastructure.config
- Nuevo: `src/test/java/com/example/reservations/infrastructure/config/AirportProviderConfigurationTest.java`
- Modificado: `src/test/java/com/example/reservations/infrastructure/config/ReservationConfigurationTest.java`

## Contenido completo de los archivos

### Configuracion y documentacion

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

#### Modificado: `README.md`

````markdown
# Reservas de vuelos — API HTTP y arquitectura hexagonal

Java 21, Spring Boot 3.5.16, Maven, PostgreSQL, Spring Data JPA y Flyway. Importar `pom.xml` en el IDE.

La entrega HTTP está en [docs/07-adaptador-http.md](docs/07-adaptador-http.md). La etapa actual del cliente externo, con inventario, contrato provisional, configuración pendiente y fuentes completas, está en [docs/08-adaptador-rest-externo.md](docs/08-adaptador-rest-externo.md).

## Cliente de ciudades externo — etapa 08

Validación del 2 de noviembre de 2026: **BUILD SUCCESS**, 112 pruebas unitarias/de arquitectura y 17 de integración contra PostgreSQL en Docker; cero fallos, errores u omisiones. También pasó la comparación del OpenAPI público existente con el runtime.

Se añadió `CityLookupClient` con implementación REST y el decorador `RemoteFirstAirportCatalog`, que respeta el puerto `AirportCatalog` existente. Está **desactivado por defecto**: todavía no hay proveedor, URL ni credenciales reales. Las pruebas sólo usan simulaciones y un servidor HTTP local.

Al habilitarlo y configurarlo, POST/PUT verifican los códigos de origen/destino antes de persistir. Se consulta primero la API; un 200 sin resultados significa ciudad inexistente y no utiliza un resultado positivo anterior. Los errores 4xx y 5xx quedan diferenciados. Sólo 5xx, fallos de transporte o saturación permiten consultar caché con TTL vigente; sin respaldo se devuelve ProblemDetail 503. Los 4xx técnicos no se trasladan como un 400 del consumidor.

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
management.endpoints.web.exposure.include=health,info
````

### Principal: com.example.reservations.application.exception

#### Nuevo: `src/main/java/com/example/reservations/application/exception/ExternalCatalogException.java`

````java
package com.example.reservations.application.exception;

/** Fallo técnico del catálogo; nunca equivale a una ciudad inexistente. Sin tipos HTTP del framework. */
public final class ExternalCatalogException extends RuntimeException {
    public enum Kind { CLIENT_ERROR, SERVER_ERROR, TRANSPORT, INVALID_RESPONSE, SATURATED }
    private final Kind kind;
    private final Integer upstreamStatus;

    public ExternalCatalogException(Kind kind, Integer upstreamStatus) {
        super("No se pudo verificar el catálogo externo: " + kind);
        this.kind = java.util.Objects.requireNonNull(kind);
        this.upstreamStatus = upstreamStatus;
    }
    public Kind kind() { return kind; }
    public Integer upstreamStatus() { return upstreamStatus; }
    public boolean permitsCacheFallback() {
        return kind == Kind.SERVER_ERROR || kind == Kind.TRANSPORT || kind == Kind.SATURATED;
    }
}
````

### Principal: com.example.reservations.infrastructure.adapter.in.rest

#### Modificado: `src/main/java/com/example/reservations/infrastructure/adapter/in/rest/ReservationExceptionHandler.java`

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
        logger.error("Error no previsto al procesar la reserva", ex);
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

### Principal: com.example.reservations.infrastructure.adapter.out.airport

#### Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/airport/CityLookupClient.java`

````java
package com.example.reservations.infrastructure.adapter.out.airport;

/** Cliente remoto interno del adaptador. El núcleo continúa usando AirportCatalog. */
@FunctionalInterface
public interface CityLookupClient {
    /** Busca la ciudad servida por el código del aeropuerto. Ausencia confirmada = false; fallo = excepción. */
    boolean exists(String airportCode);
}
````

#### Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/airport/RestCityLookupClient.java`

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
                            return containsCity(response.bodyTo(JsonNode.class), airportCode);
                        } catch (RestClientException ex) {
                            throw new ExternalCatalogException(INVALID_RESPONSE, status);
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
        if (!cities.isArray()) throw new ExternalCatalogException(INVALID_RESPONSE, 200);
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

#### Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/airport/CityLookupCache.java`

````java
package com.example.reservations.infrastructure.adapter.out.airport;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.Optional;

/** Caché local acotada, TTL desde la respuesta, sin extenderlo al leer o ante fallos. */
public final class CityLookupCache {
    private record Entry(boolean exists, Instant expiresAt) {}
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();
    private final Clock clock;
    private final Duration ttl;
    private final int capacity;

    public CityLookupCache(Clock clock, Duration ttl, int capacity) {
        this.clock = Objects.requireNonNull(clock);
        this.ttl = Objects.requireNonNull(ttl);
        if (ttl.isNegative() || ttl.isZero() || capacity < 1) throw new IllegalArgumentException("Caché inválida");
        this.capacity = capacity;
    }
    public synchronized Optional<Boolean> get(String code) {
        Entry entry = entries.get(code);
        if (entry == null) return Optional.empty();
        if (!clock.instant().isBefore(entry.expiresAt())) {
            entries.remove(code);
            return Optional.empty();
        }
        return Optional.of(entry.exists());
    }
    public synchronized void put(String code, boolean exists) {
        entries.remove(code);
        entries.put(code, new Entry(exists, clock.instant().plus(ttl)));
        if (entries.size() > capacity) entries.remove(entries.keySet().iterator().next());
    }
}
````

#### Nuevo: `src/main/java/com/example/reservations/infrastructure/adapter/out/airport/RemoteFirstAirportCatalog.java`

````java
package com.example.reservations.infrastructure.adapter.out.airport;

import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.application.port.out.AirportCatalog;
import java.util.Objects;
import java.util.concurrent.Semaphore;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.SATURATED;

/** API primero; caché vigente sólo como respaldo técnico. Sin colas de espera ni reintentos. */
public final class RemoteFirstAirportCatalog implements AirportCatalog {
    private final CityLookupClient remote;
    private final CityLookupCache cache;
    private final Semaphore permits;
    public RemoteFirstAirportCatalog(CityLookupClient remote, CityLookupCache cache, int maxConcurrent) {
        this.remote = Objects.requireNonNull(remote);
        this.cache = Objects.requireNonNull(cache);
        if (maxConcurrent < 1) throw new IllegalArgumentException("Concurrencia inválida");
        this.permits = new Semaphore(maxConcurrent);
    }
    @Override public boolean exists(String code) {
        if (!permits.tryAcquire()) return fallback(code, new ExternalCatalogException(SATURATED, null));
        try {
            boolean exists = remote.exists(code);
            cache.put(code, exists); // Una ausencia confirmada también reemplaza una entrada positiva anterior.
            return exists;
        } catch (ExternalCatalogException ex) {
            if (!ex.permitsCacheFallback()) throw ex;
            return fallback(code, ex);
        } finally {
            permits.release();
        }
    }
    private boolean fallback(String code, ExternalCatalogException failure) {
        return cache.get(code).orElseThrow(() -> failure);
    }
}
````

### Principal: com.example.reservations.infrastructure.config

#### Nuevo: `src/main/java/com/example/reservations/infrastructure/config/AirportProviderProperties.java`

````java
package com.example.reservations.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import java.net.URI;
import java.time.Duration;

@ConfigurationProperties("reservations.airport-provider")
public record AirportProviderProperties(URI baseUrl, @DefaultValue("/cities") String citiesPath,
        @DefaultValue("X-API-Key") String authHeader, String authValue,
        @DefaultValue("8") int maxConcurrent, @DefaultValue("PT5M") Duration cacheTtl,
        @DefaultValue("10000") int cacheCapacity) {
    public AirportProviderProperties {
        if (baseUrl == null || !("https".equals(baseUrl.getScheme()) || "http".equals(baseUrl.getScheme()))
                || baseUrl.getHost() == null || baseUrl.getRawUserInfo() != null || baseUrl.getQuery() != null || baseUrl.getFragment() != null)
            throw new IllegalArgumentException("URL base del proveedor inválida");
        if (citiesPath == null || !citiesPath.matches("/[A-Za-z0-9/_-]+")) throw new IllegalArgumentException("Ruta de ciudades inválida");
        if (authHeader == null || !authHeader.matches("[A-Za-z][A-Za-z0-9-]*")
                || java.util.Set.of("host", "content-length", "connection", "transfer-encoding", "accept").contains(authHeader.toLowerCase(java.util.Locale.ROOT)))
            throw new IllegalArgumentException("Nombre de cabecera de autenticación inválido");
        if (authValue == null || authValue.isBlank() || authValue.contains("\r") || authValue.contains("\n"))
            throw new IllegalArgumentException("Se requiere credencial del proveedor");
        if (maxConcurrent < 1 || cacheCapacity < 1 || cacheTtl == null || cacheTtl.isZero() || cacheTtl.isNegative())
            throw new IllegalArgumentException("Límites del proveedor inválidos");
    }
    @Override public String toString() { return "AirportProviderProperties[credentials=REDACTED]"; }
}
````

#### Nuevo: `src/main/java/com/example/reservations/infrastructure/config/AirportProviderConfiguration.java`

````java
package com.example.reservations.infrastructure.config;

import com.example.reservations.infrastructure.adapter.out.airport.*;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "reservations.airport-provider", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(AirportProviderProperties.class)
public class AirportProviderConfiguration {
    @Bean(destroyMethod = "close") CloseableHttpClient airportHttpClient(AirportProviderProperties properties) {
        var pool = PoolingHttpClientConnectionManagerBuilder.create()
                .setMaxConnTotal(properties.maxConcurrent()).setMaxConnPerRoute(properties.maxConcurrent()).build();
        // No se definen timeouts. También se deshabilitan reintentos y redirecciones del transporte.
        return HttpClients.custom().setConnectionManager(pool).disableAutomaticRetries().disableRedirectHandling().build();
    }
    @Bean CityLookupClient cityLookupClient(CloseableHttpClient airportHttpClient, AirportProviderProperties properties) {
        RestClient client = RestClient.builder().baseUrl(properties.baseUrl().toString())
                .requestFactory(new HttpComponentsClientHttpRequestFactory(airportHttpClient))
                .defaultHeader(properties.authHeader(), properties.authValue()).build();
        return new RestCityLookupClient(client, properties.citiesPath());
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
@Import(AirportProviderConfiguration.class)
public class ReservationConfiguration {
    @Bean @ConditionalOnMissingBean
    Clock reservationClock() { return Clock.systemUTC(); }
    @Bean @ConditionalOnMissingBean(AirportCatalog.class)
    AirportCatalog airportCatalog(@Value("${reservations.airports:}") String airports,
            org.springframework.beans.factory.ObjectProvider<com.example.reservations.infrastructure.adapter.out.airport.CityLookupClient> remote,
            org.springframework.beans.factory.ObjectProvider<AirportProviderProperties> settings, Clock clock) {
        var client = remote.getIfAvailable();
        if (client != null) {
            var properties = settings.getObject();
            return new com.example.reservations.infrastructure.adapter.out.airport.RemoteFirstAirportCatalog(client,
                    new com.example.reservations.infrastructure.adapter.out.airport.CityLookupCache(clock, properties.cacheTtl(), properties.cacheCapacity()),
                    properties.maxConcurrent());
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

### Pruebas: com.example.reservations.infrastructure.adapter.in.rest

#### Nuevo: `src/test/java/com/example/reservations/infrastructure/adapter/in/rest/ExternalCityValidationTest.java`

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
    CityLookupCache cache;
    @BeforeEach void setup() {
        var builder = RestClient.builder().baseUrl("https://provider.example");
        server = MockRestServiceServer.bindTo(builder).build();
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        cache = new CityLookupCache(clock, Duration.ofMinutes(5), 10);
        var airports = new RemoteFirstAirportCatalog(new RestCityLookupClient(builder.build(), "/cities"), cache, 2);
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
    @Test void postChecksBothCitiesAndEmpty200OverridesOldPositiveCache() throws Exception {
        cache.put("CUZ", true);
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
    @Test void serverFailureCanUseFreshCacheAfterAttemptingBothRemoteLookups() throws Exception {
        cache.put("LIM", true); cache.put("CUZ", true);
        server.expect(requestTo("https://provider.example/cities?airportCode=LIM")).andRespond(withServerError());
        server.expect(requestTo("https://provider.example/cities?airportCode=CUZ")).andRespond(withServerError());
        when(store.saveWithEvent(any(), eq(-1L), any())).thenReturn(persisted());
        create().andExpect(status().isCreated());
        verify(store).saveWithEvent(any(), eq(-1L), any());
    }
    @Test void upstream401DoesNotBecomeAUserErrorOrUseCachedSuccess() throws Exception {
        cache.put("LIM", true);
        server.expect(anything()).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        create().andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.codigo").value("CATALOGO_NO_DISPONIBLE"));
        verifyNoInteractions(store);
    }
}
````

### Pruebas: com.example.reservations.infrastructure.adapter.out.airport

#### Nuevo: `src/test/java/com/example/reservations/infrastructure/adapter/out/airport/RestCityLookupClientTest.java`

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

#### Nuevo: `src/test/java/com/example/reservations/infrastructure/adapter/out/airport/RemoteFirstAirportCatalogTest.java`

````java
package com.example.reservations.infrastructure.adapter.out.airport;

import com.example.reservations.application.exception.ExternalCatalogException;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RemoteFirstAirportCatalogTest {
    Clock clock = Clock.fixed(Instant.parse("2026-11-02T00:00:00Z"), ZoneOffset.UTC);
    CityLookupCache cache = new CityLookupCache(clock, Duration.ofMinutes(5), 10);
    @Test void alwaysCallsApiFirstAndEmptySuccessReplacesPositiveCache() {
        CityLookupClient remote = mock(CityLookupClient.class);
        when(remote.exists("LIM")).thenReturn(true, false).thenThrow(new ExternalCatalogException(SERVER_ERROR, 503));
        var catalog = new RemoteFirstAirportCatalog(remote, cache, 2);
        assertThat(catalog.exists("LIM")).isTrue();
        assertThat(catalog.exists("LIM")).isFalse();
        assertThat(catalog.exists("LIM")).isFalse();
        verify(remote, times(3)).exists("LIM");
    }
    @Test void onlyTechnicalTransientFailuresPermitCachedFallback() {
        cache.put("LIM", true);
        for (var kind : new ExternalCatalogException.Kind[]{SERVER_ERROR, TRANSPORT}) {
            var failure = new ExternalCatalogException(kind, null);
            var catalog = new RemoteFirstAirportCatalog(code -> { throw failure; }, cache, 2);
            assertThat(catalog.exists("LIM")).isTrue();
            assertThatThrownBy(() -> catalog.exists("CUZ")).isSameAs(failure);
        }
        for (var kind : new ExternalCatalogException.Kind[]{CLIENT_ERROR, INVALID_RESPONSE}) {
            var failure = new ExternalCatalogException(kind, 400);
            var catalog = new RemoteFirstAirportCatalog(code -> { throw failure; }, cache, 2);
            assertThatThrownBy(() -> catalog.exists("LIM")).isSameAs(failure);
        }
    }
    @Test void expiryIsStrictAndNeitherFallbackNorReadExtendsTtl() {
        Clock moving = mock(Clock.class);
        Instant now = clock.instant();
        when(moving.instant()).thenReturn(now);
        var expiring = new CityLookupCache(moving, Duration.ofSeconds(10), 2);
        expiring.put("LIM", true);
        var failure = new ExternalCatalogException(TRANSPORT, null);
        var catalog = new RemoteFirstAirportCatalog(code -> { throw failure; }, expiring, 1);
        when(moving.instant()).thenReturn(now.plusSeconds(9));
        assertThat(catalog.exists("LIM")).isTrue();
        when(moving.instant()).thenReturn(now.plusSeconds(10));
        assertThatThrownBy(() -> catalog.exists("LIM")).isSameAs(failure);
        assertThat(expiring.get("LIM")).isEmpty();
    }
    @Test void cacheHasBoundedCapacityAndReplacesExistingKeys() {
        var small = new CityLookupCache(clock, Duration.ofMinutes(1), 2);
        small.put("LIM", true); small.put("CUZ", true); small.put("LIM", false); small.put("AQP", true);
        assertThat(small.get("CUZ")).isEmpty();
        assertThat(small.get("LIM")).contains(false);
        assertThat(small.get("AQP")).contains(true);
    }
    @Test void saturationDoesNotQueueAndPermitsAreReleased() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        var catalog = new RemoteFirstAirportCatalog(code -> {
            calls.incrementAndGet(); entered.countDown();
            try { if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("test stalled"); }
            catch (InterruptedException ex) { throw new AssertionError(ex); }
            return true;
        }, cache, 1);
        cache.put("CUZ", false);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var first = executor.submit(() -> catalog.exists("LIM"));
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(catalog.exists("CUZ")).isFalse();
                assertThatThrownBy(() -> catalog.exists("AQP")).isInstanceOfSatisfying(ExternalCatalogException.class,
                        ex -> assertThat(ex.kind()).isEqualTo(SATURATED));
                assertThat(calls.get()).isEqualTo(1);
            } finally { release.countDown(); }
            assertThat(first.get(5, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(catalog.exists("AQP")).isTrue();
        assertThat(calls.get()).isEqualTo(2);
    }
    @Test void failedCallsReleasePermitsAndInvalidLimitsAreRejected() {
        var remote = mock(CityLookupClient.class);
        when(remote.exists("LIM")).thenThrow(new ExternalCatalogException(CLIENT_ERROR, 401)).thenReturn(true);
        var catalog = new RemoteFirstAirportCatalog(remote, cache, 1);
        assertThatThrownBy(() -> catalog.exists("LIM")).isInstanceOf(ExternalCatalogException.class);
        assertThat(catalog.exists("LIM")).isTrue();
        assertThatIllegalArgumentException().isThrownBy(() -> new RemoteFirstAirportCatalog(remote, cache, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new CityLookupCache(clock, Duration.ZERO, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> new CityLookupCache(clock, Duration.ofSeconds(1), 0));
    }
}
````

### Pruebas: com.example.reservations.infrastructure.config

#### Nuevo: `src/test/java/com/example/reservations/infrastructure/config/AirportProviderConfigurationTest.java`

````java
package com.example.reservations.infrastructure.config;

import com.example.reservations.application.exception.ExternalCatalogException;
import com.example.reservations.infrastructure.adapter.out.airport.CityLookupClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;
import static com.example.reservations.application.exception.ExternalCatalogException.Kind.*;

class AirportProviderConfigurationTest {
    ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(AirportProviderConfiguration.class);
    @Test void disabledByDefaultAndFailsFastWhenEnabledWithoutCredentials() {
        runner.run(c -> assertThat(c).doesNotHaveBean(CityLookupClient.class));
        runner.withPropertyValues("reservations.airport-provider.enabled=true",
                "reservations.airport-provider.base-url=https://provider.example").run(c -> assertThat(c).hasFailed());
    }
    @Test void realTransportSendsBearerAndDoesNotRetry503OrFollowRedirects() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var calls = new AtomicInteger();
        var redirects = new AtomicInteger();
        var status = new AtomicInteger(200);
        var receivedAuth = new java.util.concurrent.atomic.AtomicReference<String>();
        var receivedQuery = new java.util.concurrent.atomic.AtomicReference<String>();
        server.createContext("/cities", exchange -> {
            calls.incrementAndGet();
            receivedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            receivedQuery.set(exchange.getRequestURI().getQuery());
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.getResponseHeaders().add("Retry-After", "0");
            exchange.getResponseHeaders().add("Location", "/redirected");
            byte[] body = "{\"cities\":[{\"airportCode\":\"LIM\",\"name\":\"Lima\"}]}".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status.get(), body.length);
            exchange.getResponseBody().write(body); exchange.close();
        });
        server.createContext("/redirected", exchange -> { redirects.incrementAndGet(); exchange.sendResponseHeaders(200, -1); exchange.close(); });
        server.start();
        try {
            runner.withPropertyValues("reservations.airport-provider.enabled=true",
                    "reservations.airport-provider.base-url=http://127.0.0.1:" + server.getAddress().getPort(),
                    "reservations.airport-provider.auth-header=Authorization",
                    "reservations.airport-provider.auth-value=Bearer test-token").run(c -> {
                assertThat(c).hasNotFailed();
                var client = c.getBean(CityLookupClient.class);
                assertThat(client.exists("LIM")).isTrue();
                status.set(503);
                assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                        ex -> assertThat(ex.kind()).isEqualTo(SERVER_ERROR));
                status.set(302);
                assertThatThrownBy(() -> client.exists("LIM")).isInstanceOfSatisfying(ExternalCatalogException.class,
                        ex -> assertThat(ex.kind()).isEqualTo(INVALID_RESPONSE));
                assertThat(calls.get()).isEqualTo(3);
                assertThat(redirects.get()).isZero();
                assertThat(receivedAuth.get()).isEqualTo("Bearer test-token");
                assertThat(receivedQuery.get()).isEqualTo("airportCode=LIM");
                assertThat(c.getBean(AirportProviderProperties.class).toString()).doesNotContain("test-token");
            });
        } finally { server.stop(0); }
    }
    @Test void invalidConfigurationIsRejectedWithoutOpeningConnections() {
        String[] defaults = {"reservations.airport-provider.enabled=true",
                "reservations.airport-provider.base-url=https://provider.example",
                "reservations.airport-provider.auth-value=test-token"};
        for (String invalid : new String[]{
                "reservations.airport-provider.base-url=ftp://provider.example",
                "reservations.airport-provider.base-url=https://user:password@provider.example",
                "reservations.airport-provider.base-url=https://provider.example?token=secret",
                "reservations.airport-provider.base-url=https://provider.example#fragment",
                "reservations.airport-provider.cities-path=https://other.example/cities",
                "reservations.airport-provider.auth-header=Host",
                "reservations.airport-provider.auth-header=bad header",
                "reservations.airport-provider.auth-value=",
                "reservations.airport-provider.max-concurrent=0",
                "reservations.airport-provider.cache-capacity=0",
                "reservations.airport-provider.cache-ttl=PT0S",
                "reservations.airport-provider.cache-ttl=-PT1S"}) {
            runner.withPropertyValues(defaults).withPropertyValues(invalid).run(c -> assertThat(c).hasFailed());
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
                        .isInstanceOf(com.example.reservations.infrastructure.adapter.out.airport.RemoteFirstAirportCatalog.class));
    }
}
````
