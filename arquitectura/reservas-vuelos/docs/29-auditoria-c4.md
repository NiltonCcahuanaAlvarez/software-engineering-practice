# 29 — Auditoría de los diagramas C4

Etapa: revisión. Fecha: 2026-11-09. Entrada: los dos bloques Mermaid de [`docs/28-diagramas-c4.md`](28-diagramas-c4.md) (C1 en las líneas 61–84 y C2 en las líneas 88–123 de ese archivo), sus tablas de elementos (líneas 27–38) y de relaciones (líneas 46–55), contrastados con `compose.yaml`, `application*.properties`, los adaptadores de `infrastructure/adapter/in` y `out`, los ADR y `docs/13-topologia-mensajeria.md`.
Las secciones 1 a 8 **identifican y ordenan** (no corrigen los diagramas); la remediación posterior está en la sección 9. Las líneas que se citan valen para el archivo de hoy y envejecen con la primera edición.

> **Quién audita a quién.** Escribí los diagramas en el paso anterior y los doy por buenos en su cierre («renderizan sin errores», «`C4DiagramsTest` impide que se rompan»). Esta auditoría encontró que **una flecha no se dibuja** y que esa prueba no podía verla. Lo que sigue es lo que se midió, no lo que se esperaba.

## 0. Diferencias entre el requerimiento y el repositorio real

| El requerimiento dice | El repositorio contiene |
| --- | --- |
| `application.yml` | `application.properties` (y `application-local`, `application-prod`) |
| `CACHE_REDIS_ENABLED`, `CATALOG_BASE_URL`, `JWT_JWK_SET_URI` | `AIRPORT_CACHE_REDIS_ENABLED`, `RESERVATIONS_AIRPORT_PROVIDER_BASE_URL`, `OIDC_JWK_SET_URI` |
| `compose.yaml` con PostgreSQL 17, `api-catalog` y su MySQL | `postgres:18-alpine`; `api-catalog` es un stub de Python sin MySQL |
| `infrastructure/adapter/in` con `ops` | Sólo `messaging`, `rest` y `scheduling`: no hay adaptador de operaciones; Actuator lo sirve Spring Boot |
| `docs/messaging/topology.md`, cuatro hechos, dos dead letters | `docs/13-topologia-mensajeria.md`; tres hechos publicados y una DLQ |
| Las etapas 09–28 «registran lo decidido» | `docs/etapas/` no existe; se usaron los `docs/NN-*.md` y los ADR |

## 1. Resultado del renderizado

Se renderizó cada bloque con `mermaid.parse` + `mermaid.render` en el navegador integrado, con tres versiones de Mermaid cargadas desde un CDN público (sin herramientas de pago), y se leyó el texto del SVG resultante para saber **qué se dibujó de verdad**.

| Bloque | Mermaid 10.9.3 | Mermaid 11.4.1 | Mermaid 11.12.0 | Elementos declarados → dibujados | `Rel` declaradas → etiquetas dibujadas |
| --- | --- | --- | --- | --- | --- |
| C1 (líneas 61–84) | Renderiza | Renderiza | Renderiza | 6 → 6 | 5 → 5 |
| C2 (líneas 88–123) | Renderiza | Renderiza | Renderiza | 9 → 9 (+ el límite) | **9 → 8** |

Ningún bloque falla: **no hay hallazgo de sintaxis**. Pero «renderiza» no es «dibuja todo»: en las tres versiones falta una etiqueta del C2 (H1). Las pruebas con GitHub y con otros visores no se hicieron.

## 2. Hallazgos

Severidad: **Máxima** = el dibujo omite o inventa algo central, o no renderiza; **Alta** = engaña sobre una decisión de diseño; **Media** = impreciso de una forma que cambia una conclusión; **Baja** = inconsistencia que no cambia la conclusión. Por la regla del requerimiento, toda discrepancia con el sistema empieza en Máxima; se baja sólo con la razón escrita.

| # | Hallazgo | Categoría | Dónde | Evidencia contraria | Impacto | Severidad |
| --- | --- | --- | --- | --- | --- | --- |
| H1 | La flecha **«Publica hechos desde la outbox (opcional)» no se dibuja**. Dos `Rel` comparten origen y destino (`app` → `rabbitmq`) y el visor conserva sólo la última. Se comprobó: invirtiendo el orden de las dos, sobrevive la otra | Elemento faltante | C2, línea 112 (la perdida) y 113 (la que sobrevive); estilo en 120 | `MessagingScheduler` (el relay `@Scheduled`) y `RabbitEventPublisher` (`exchangeDeclare`, `confirmSelect`) publican hacia el broker; `docs/28` R8 (línea 53) la declara; el texto del SVG en 10.9.3, 11.4.1 y 11.12.0 sólo trae las etiquetas de la lectura | El único flujo de **publicación** —la razón de que exista RabbitMQ— no está en el diagrama. Se ve a la aplicación leyendo del broker y a Notificaciones leyendo del broker, y nadie escribe en él. Quien lea sólo el dibujo concluye que el sistema no emite hechos | **Máxima** |
| H2 | El **catálogo de ciudades se marca «opcional; degrada»** con el mismo color y el mismo texto que Redis y RabbitMQ. Redis y el broker nunca hacen fallar una petición; el catálogo, **encendido**, sí | Opcionalidad | C1 línea 77 y 81; C2 líneas 109 y 118 | `docs/16` fila «Fallback» (línea 66): sin dato viejo, `503 CATALOGO_NO_DISPONIBLE`; el dato viejo es sólo positivo y dura 2 h (ADR 0016). `ResilientAirportExistenceCache` y el relay, en cambio, convierten el fallo en *miss* o en fila pendiente | El lector equipara tres dependencias y concluye que ninguna tumba una escritura. Un `POST`/`PUT` con el catálogo caído y sin dato viejo se rechaza. Es la decisión de degradación que el diagrama debía contar | **Alta** (se baja de Máxima: la etiqueta dice «degrada» y `docs/28` R3 lo explica, pero el dibujo sólo muestra el color igual) |
| H3 | El **Sistema de notificaciones y su flecha de lectura no existen en el sistema**, y el C2 dibuja **dos consumidores de la misma cola** (`app` y `notificaciones` → `rabbitmq`) | Elemento sobrante | C1 líneas 73 y 78; C2 líneas 104, 113 y 114 | ADR 0013 «Contexto»: «No hay un servicio de notificaciones»; `adapter/out/notification` sólo tiene `package-info.java`; el único consumidor es `RabbitNotificationConsumer` y su efecto `LocalNotificationEffect` sólo anota la aceptación. `docs/13` §2: cada consumidor tiene **su propia cola**; las instancias compiten sólo entre sí | Lo dibujado es una intención o un contrato, no el sistema que corre. Con ambos lectores sobre `notifications.reservations.v1`, el consumidor de referencia **le quitaría mensajes** al externo | **Alta** (se baja de Máxima: la descripción del elemento dice «Su implementación no está en este repositorio» y `docs/28` §0 lo declara; el daño es menor que el de una omisión silenciosa) |
| H4 | La nota dice que Redis y RabbitMQ **«no están en la ruta de una petición»** y que, si Redis falla, **«se consulta al origen»**. Con Redis encendido, `POST` y `PUT` lo consultan (a prueba de fallos), y cuando su circuito se abre usan una **copia local por instancia** de ≤ 1 min | Opcionalidad (texto) | `docs/28` línea 129 y R7 (línea 52) | `CircuitBreakingAirportExistenceCache` (comentario de clase: «se usa una copia local por instancia, con TTL corto»); `application.properties`, bloque `redis-breaker`: «Copia local 1 min como máximo»; `docs/10` línea 156 dice lo contrario («no se usa una segunda copia local») | Quien decide por esa nota cree que Redis caído devuelve datos frescos del origen; durante ese minuto se sirven datos de la copia local. Es poco, pero es justo la frase «la decisión central de degradación» | **Media** |
| H5 | **PostgreSQL y el IdP no se distinguen** de lo opcional, y la tabla dice que sin IdP «**bloquea**». Con el IdP caído y las claves en caché se sigue **hasta 1 h** | Opcionalidad / etiqueta | `docs/28` R2 (línea 47) y línea 129; los diagramas no marcan nada como obligatorio | `JwksDecoders`: `CACHE_TTL_MS` = 5 min y `OUTAGE_TOLERANCE_MS` = 1 h; con emisor sin configurar (`reservationJwtDecoder`) se rechaza todo | Se subestima lo que tarda en notarse una caída del IdP y no hay forma de ver en el dibujo qué sí es imprescindible | **Media** |
| H6 | **«HTTPS/JSON» en la API se dibuja como si siempre fuera TLS.** Sólo lo es en el perfil `prod`; en `compose` y en local la API sirve HTTP | Etiqueta (protocolo) | C1 línea 75; C2 línea 106 | `application-prod.properties`: `server.ssl.enabled=true`; `compose.yaml`: `SPRING_PROFILES_ACTIVE: compose` con el comentario «HTTP sin TLS»; `ProductionSecurityGuard` sólo exige HTTPS al proveedor del catálogo | Un diagrama que se usa para revisar seguridad afirma TLS donde el despliegue del repositorio no lo tiene. Está dicho en `docs/28` §5 (línea 139), no en el dibujo | **Media** |
| H7 | La relación con Notificaciones **cambia de sentido entre niveles**: en el C1 va **del sistema a Notificaciones** («Publica…») y en el C2 va **de Notificaciones al broker** («Consume…»). No se ve un camino del sistema a Notificaciones | Contradicción entre niveles (dirección) | C1 línea 78; C2 líneas 112–114 | `docs/13` §1: el relay publica en el exchange y el consumidor lee de su cola; el C2 sólo muestra al que inicia la conexión, el C1 muestra el flujo de datos | Cada nivel es coherente consigo mismo, pero dos convenciones distintas para «dirección» obligan a inferir. Con H1 el C2 ni siquiera tiene la flecha de publicar | **Media** |
| H8 | La **verificación declarada es más fuerte que la real**. `docs/28` dice que `C4DiagramsTest` «impide que se rompan» los diagramas, y que renderizaron «sin errores». La prueba cuenta las `Rel` del **texto fuente**, no las dibujadas, y la comprobación de render no está en el repositorio | Sintaxis (verificación) | `docs/28` §6, párrafo «Verificación de sintaxis»; `C4DiagramsTest.everyArrowHasALabelAndAProtocolAndTouchesDeclaredElements` | Las 9 `Rel` del C2 pasan la prueba y 8 se dibujan (§1). El script de render vivió en un directorio temporal | Un cambio futuro puede volver a perder flechas sin que nada falle, y quien confíe en esa frase no revisará | **Media** |
| H9 | Las **etiquetas no dicen lo mismo que las tablas** que las declaran: R1 omite «listado» (la descripción del sistema en el C1, línea 70, sí lo dice); R5 omite «no publicado» | Etiqueta | C1 línea 75, C2 líneas 106–107, contra `docs/28` líneas 46 y 50 | `ReservationController`: `GET` de lista (`@GetMapping`); `ManagementSecurityConfiguration` y ADR 0020 | Poco: la tabla es la fuente, pero el dibujo dice menos que ella | **Baja** |
| H10 | **Etiquetas que pisan una caja.** Medido en el SVG de 11.12.0: en el C1 «Pide claves (JWKS)» y su protocolo tocan la caja del sistema; en el C2 «Crea, consulta, modifica y cancela reservas» toca una caja. Es legibilidad, no estética, sólo en la medida en que tapa el texto de la caja | Legibilidad | C1 línea 76; C2 línea 106 | Medición de cajas y textos del SVG (ver §4, H10). `docs/28` §5 ya lo reconoce como límite del visor | Alguien sin contexto lee mal esa flecha. No cambia ninguna conclusión | **Baja** |
| H11 | **«Aplicación de reservas» es un nombre que sólo existe en los diagramas.** El repositorio llama a esa unidad `reservations` (servicio de `compose.yaml`), `flight-reservations` (artefacto del pom y de la imagen) y «Reservas» (`docs/13`). Los demás nombres sí se usan en el repositorio («Catálogo de ciudades» en `docs/16` y en el ADR 0016, «RabbitMQ», «PostgreSQL») | Etiqueta (nombres) | C2 línea 96 | `compose.yaml` (servicio `reservations`), `pom.xml` (`flight-reservations`), `docs/13`; `grep -rn "Aplicación de reservas"` no encuentra nada fuera de `docs/28` y `docs/29` | Quien busque ese nombre en el código o en la configuración no lo encuentra a la primera | **Baja** |

## 3. Elementos y relaciones: lo dibujado contra lo declarado y contra el sistema

La columna «dibujado» sale del texto del SVG renderizado (§1), no del código fuente del bloque.

| Elemento o relación | ¿Dibujado? | ¿Declarado en `docs/28`? | ¿Está en el sistema? | ¿Coinciden nombre, protocolo y dirección? |
| --- | --- | --- | --- | --- |
| Pasajero | C1, C2 | Sí | Es el cliente de la API (no hay código propio) | Sí; misma descripción en C1 y C2 |
| Operaciones | C1, C2 | Sí | Es quien consume Actuator (`ManagementSecurityConfiguration`) | Sí |
| Proveedor de identidad (IdP) | C1, C2 | Sí | `JwksDecoders` (JWKS), `SecurityConfiguration` | Sí; mismo nombre y rol |
| Catálogo de ciudades (api-catalog) | C1, C2 | Sí | `RestCityLookupClient`; stub sólo en compose | Sí; ver H2 (opcionalidad) |
| Sistema de notificaciones | C1, C2 | Sí | **No**: sólo existe el consumidor de referencia | Mismo nombre y rol en ambos niveles; ver H3 |
| Sistema de reservas de vuelos / límite del C2 | C1 / C2 | Sí | Sí | Sí |
| Aplicación de reservas | C2 | Sí | Sí (pom: Java 21, Spring Boot 3.5.16) | Sí |
| PostgreSQL 18 | C2 | Sí | Sí (`compose.yaml`, ITs y CI usan `postgres:18-alpine`) | Sí |
| Redis 7.4 | C2 | Sí | Sí (`compose.yaml`, `RedisAirportCacheIT`, CI) | Sí |
| RabbitMQ 4.2 | C2 | Sí | Sí (`compose.yaml`, `RabbitMessagingIT`) | Sí |
| R1 Pasajero → aplicación (HTTPS/JSON) | C1, C2 | Sí | Sí (`/api/v1/reservas`) | Dirección sí; protocolo sólo en `prod` (H6); la etiqueta omite «listado» (H9) |
| R2 aplicación → IdP (JWKS, HTTPS/JSON) | C1, C2 | Sí | Sí (`JwksDecoders`, la aplicación pide las claves) | Sí |
| R3 aplicación → catálogo (HTTPS/JSON) | C1, C2 | Sí | Sí (`RestCityLookupClient`) | Dirección y protocolo sí; ver H2 |
| R4 sistema → Notificaciones (asíncrono) | C1 | Sí | Sólo hasta el broker | Ver H7 |
| R5 Operaciones → aplicación (HTTP, puerto 9090) | C1, C2 | Sí | Sí (`management.server.port`) | Sí; la etiqueta omite «no publicado» (H9) |
| R6 aplicación → PostgreSQL (JDBC) | C2 | Sí | Sí | Sí |
| R7 aplicación → Redis (RESP) | C2 | Sí | Sí (`RedisAirportExistenceCache`) | Sí; texto de la tabla impreciso (H4) |
| R8 aplicación → RabbitMQ, **publica** (AMQP) | **No** | Sí | Sí (`MessagingScheduler`, `RabbitEventPublisher`) | **No está dibujada** (H1) |
| R9 aplicación → RabbitMQ, **consume** (AMQP) | C2 | Sí | Sí (`RabbitNotificationConsumer`) | Sí |
| R10 Notificaciones → RabbitMQ (AMQP) | C2 | Sí | **No** | Ver H3 |

**En el sistema y no en el diagrama.** Se recorrieron las entradas y salidas reales:
- Entradas (`adapter/in`): `rest` (R1), `messaging` (R9), `scheduling` (relay: R8, no dibujada) y Actuator (R5). No hay más.
- Salidas (`adapter/out`): `persistence` (R6), `cache` (R7), `messaging` (R8), `airport` (R3). Los tres usos de un cliente HTTP en `src/main` son `RestCityLookupClient`, su configuración y `JwksDecoders`: coinciden con R3 y R2.
- Sólo faltan, por decisión del nivel, las cosas de §5 (Swagger UI, Prometheus y Grafana, el contenedor de `compose`).

**Sistema desactualizado respecto del diagrama (punto 9).** Se revisó si los pasos 22–27 cambiaron el mapa: el servicio `reservations` de `compose.yaml` y la imagen no añaden contenedores lógicos; el puerto 9090 sigue sin publicarse (ADR 0022); los endpoints `outbox` y `messaging-dlq` que suponía el requerimiento no existen, y el diagrama no los dibuja. **Sin hallazgo.**

## 4. Cómo detectar cada hallazgo

| # | Verificación concreta | Resultado si está bien | Resultado si está mal |
| --- | --- | --- | --- |
| H1 | (a) En el fuente: `grep -oE 'Rel\(\w+, *\w+' docs/28-diagramas-c4.md \| sort \| uniq -d`. (b) En el visor: renderizar y comparar el número de etiquetas de relación del SVG con el de `Rel` del bloque (`[...svg.querySelectorAll('text')]`) | Ningún par repetido; mismas cifras | Hoy: `Rel(app, rabbitmq` repetido; 9 declaradas y 8 dibujadas |
| H2 | Leer la fila «Fallback» de `docs/16` y repasar qué dependencias hacen fallar una petición; comparar con el color de las flechas ocre | Sólo lo que nunca falla una petición va en ocre, o el texto distingue «puede rechazar» | Hoy: catálogo, Redis y RabbitMQ con el mismo estilo |
| H3 | `ls src/main/java/com/example/reservations/infrastructure/adapter/in` y `grep -rn "notificaciones\|Notification" src/main` buscando un cliente del sistema de notificaciones; y revisar el ADR 0013 | Un adaptador o un servicio que corresponda a cada elemento externo | Hoy: no hay ninguno para Notificaciones; sólo `RabbitNotificationConsumer` |
| H4 | Leer `CircuitBreakingAirportExistenceCache` y `redis-breaker` en `application.properties`; contrastar con la frase de `docs/28` línea 129 y R7 | La nota nombra la copia local | Hoy: dice «origen» y «no están en la ruta» |
| H5 | `grep -n "OUTAGE_TOLERANCE_MS\|CACHE_TTL_MS" src/main/java/com/example/reservations/infrastructure/security/JwksDecoders.java` | La tabla da la misma ventana | Hoy: dice «bloquea» sin matiz |
| H6 | `grep -n "ssl" src/main/resources/application*.properties` y leer `SPRING_PROFILES_ACTIVE` en `compose.yaml` | La etiqueta o la leyenda dice en qué perfil hay TLS | Hoy: «HTTPS/JSON» sin condición |
| H7 | Comparar, flecha por flecha, el sentido de cada relación entre C1 y C2 (cuadro de §3) | Una misma convención de dirección | Hoy: C1 «sistema → Notificaciones»; C2 «Notificaciones → broker» |
| H8 | Quitar a propósito una flecha del dibujo (p. ej. repetir un par) y correr `C4DiagramsTest` | La prueba falla | Hoy: pasa con 9 `Rel` de las que se dibujan 8 |
| H9 | Comparar la etiqueta de cada `Rel` con la columna «qué viaja» de la tabla de relaciones | Mismos verbos y mismas condiciones | Hoy: R1 sin «listado», R5 sin «no publicado» |
| H10 | En el visor: medir `getBBox()` de cada texto de relación contra el de cada caja, y mirar el dibujo | Ninguna etiqueta toca una caja | Hoy: «Pide claves (JWKS)» (C1) y «Crea, consulta…» (C2) |
| H11 | Buscar cada nombre del diagrama en el repositorio (`grep -rn "Aplicación de reservas"`; lo mismo con los demás) y en `compose.yaml` y el pom | El nombre aparece en el código o en la documentación del repositorio | Hoy: «Aplicación de reservas» no aparece fuera de `docs/28` y `docs/29`; los demás nombres sí |

Además, para cualquier cambio futuro: **pedirle el diagrama a alguien que no conozca el proyecto y anotar cada pregunta que haga** (punto 10). No se hizo en esta etapa (no hay otra persona en el repositorio); la sustituyen las verificaciones de arriba y queda como límite.

## 5. Mitigación propuesta (sin reescribir los diagramas)

| # | Mitigación |
| --- | --- |
| H1 | Dejar una sola `Rel` por par origen–destino (por ejemplo, fusionar publicar y consumir en una etiqueta, o separar el consumidor de referencia en otro elemento) y volver a medir las etiquetas dibujadas |
| H2 | Distinguir lo que **puede rechazar una petición** (catálogo encendido, IdP, PostgreSQL) de lo que **nunca la rechaza** (Redis, RabbitMQ): texto en la etiqueta del catálogo («sin dato viejo, rechaza») y un estilo distinto del de Redis y RabbitMQ |
| H3 | Decidir con el autor: o se deja el sistema externo como contrato (y se saca la segunda lectura de la misma cola, o se le da cola propia en el texto), o se dibuja sólo el consumidor de referencia. Hasta decidir, la descripción ya lo dice |
| H4 | Corregir R7 y la nota de §5: Redis está en la ruta de `POST`/`PUT` cuando se enciende, falla abierto y, con el circuito abierto, usa una copia local de ≤ 1 min; y reconciliar `docs/10` línea 156 |
| H5 | Escribir en R2 la ventana real (5 min de caché y 1 h de tolerancia) y marcar PostgreSQL e IdP como imprescindibles en la leyenda |
| H6 | Añadir a la etiqueta o a la leyenda «TLS en el perfil `prod`; HTTP en `compose`» |
| H7 | Elegir una convención de dirección (quién inicia o hacia dónde van los datos), escribirla en la leyenda y aplicarla a los dos niveles |
| H8 | Hacer que la prueba falle ante un par repetido y que la comprobación de render viva en el repositorio (un script que cuente etiquetas dibujadas); corregir la frase de `docs/28` §6 |
| H9 | Alinear las etiquetas con la tabla (o la tabla con las etiquetas) |
| H10 | Acortar las dos etiquetas o ensanchar la separación entre cajas; volver a medir |
| H11 | Usar el nombre del repositorio (`reservations`) o declarar la equivalencia con «Aplicación de reservas» en la tabla de elementos |

## 6. Simplificaciones deliberadas (no son hallazgos)

| Qué | Por qué no es un hallazgo |
| --- | --- |
| El C1 no muestra PostgreSQL, Redis ni RabbitMQ | Es lo que corresponde al nivel de contexto |
| El C1 llama a la relación con Notificaciones «Mensajería asíncrona», que no es uno de los protocolos del requerimiento | El C1 no puede nombrar AMQP sin mostrar el broker; el C2 sí lo hace |
| Los diagramas no incluyen el camino del Pasajero al IdP para obtener su token | No pasa por este sistema; `docs/28` §5 lo dice |
| Prometheus, Grafana, Loki y Alloy, el contenedor `reservations` de `compose` y la imagen no están como contenedores | Son herramientas de Operaciones y de despliegue, opcionales; el C2 dibuja unidades lógicas del sistema |
| Swagger UI y el documento OpenAPI no se dibujan | Están apagados en `prod` por omisión (`API_DOCS_ENABLED`) y son una entrada más de la misma API |
| Un `Rel` por tipo de uso y no por endpoint | El nivel de contenedores no baja a rutas ni a clases |
| La separación entre usuario de ejecución y de migraciones de Flyway | Es un detalle de configuración de PostgreSQL, no un contenedor ni una relación nueva |
| La disposición de las cajas y los cruces de líneas | La decide el visor y está dicho como límite en `docs/28` §5 |

## 7. Orden sugerido de corrección

Criterio: **cuánto daño hace creerle al diagrama equivocado**, no lo fácil que es corregirlo.

1. **H1**: omite el flujo central de la mensajería. Es la única falla que cambia lo que se entiende del sistema sin que nada avise.
2. **H2**: hace creer que el catálogo falla como Redis o el broker; afecta a la decisión de degradación.
3. **H3**: dibuja algo que no corre y un doble consumo que perdería mensajes. Requiere una decisión antes de corregirse.
4. **H4** y **H5**: texto de apoyo impreciso sobre qué se degrada y cuánto tarda en notarse.
5. **H6**: afirma TLS donde el despliegue del repositorio no lo tiene.
6. **H7**: dos convenciones de dirección; se resuelve junto con H1.
7. **H8**: la prueba que debió detectar H1; se corrige justo después, o H1 reaparecerá.
8. **H9, H10, H11**: precisión de etiquetas y nombres; no cambian ninguna conclusión.

## 8. Límites de esta auditoría

- Quien audita es quien dibujó (ver el aviso del principio).
- Los contrastes con el código son por lectura; no se levantó el sistema para observar las relaciones en vivo.
- El renderizado se probó con tres versiones de Mermaid en un solo navegador; no en GitHub.
- No se hizo la lectura por una persona ajena al proyecto (punto 10).
- La causa de H1 («gana la última `Rel` de un mismo par») se comprobó invirtiendo el orden en Mermaid 11.12.0; en las otras dos versiones se comprobó el síntoma, no la causa.

## 9. Remediación (9 de noviembre de 2026)

Se corrigió `docs/28-diagramas-c4.md` (los dos bloques, las tablas, las notas y las leyendas) y se reforzó su prueba. Una advertencia sobre **H3**: la auditoría decía que requería una decisión del autor y la respuesta fue «sí, corregir» sin elegir; apliqué la opción de menor riesgo (dejar el sistema externo como contrato y volver explícito que el consumidor de referencia y Notificaciones son **alternativos**) y después el usuario confirmó mantenerlo, de modo que esa opción quedó como decisión y no como suposición.

| # | Qué se hizo | Estado |
| --- | --- | --- |
| H1 | Se quitó el par repetido: ahora `app → rabbitmq` sólo publica y `rabbitmq → app` es la entrega al consumidor de referencia. El C2 dibuja **9 de 9** etiquetas (antes 8 de 9) en Mermaid 10.9.3, 11.4.1 y 11.12.0 | Corregido |
| H2 | La flecha al catálogo dice «opcional, puede rechazar» y va en **rojo**; Redis y RabbitMQ siguen en ocre («nunca rechaza una petición»); leyendas en los dos niveles y nota «Qué depende de qué» reescrita en tres grupos | Corregido |
| H3 | El Sistema de notificaciones **se mantiene** como contrato, con su descripción («no está en este repositorio»). Se quitó el segundo lector: ahora las dos flechas salen del broker y se llaman «alternativo», con una nota que dice que **no deben estar activos a la vez** y que el código no lo impone | **Resuelto por decisión del usuario** (9 de noviembre de 2026, «Mantenerlo»): el Sistema de notificaciones se queda en los diagramas como contrato, con su descripción de que no está en este repositorio |
| H4 | Nota y R7 corregidas: Redis está en la ruta cuando se enciende, falla abierto y, con el circuito abierto o agotado el tope de espera, usa una copia local de ≤ 1 min. `docs/10` recibió una enmienda fechada (no se reescribió) | Corregido |
| H5 | R2 y la nota dicen 5 min de caché y 1 h de tolerancia; las leyendas declaran PostgreSQL y el IdP como imprescindibles | Corregido |
| H6 | Las etiquetas de la API dicen «TLS en prod»; la leyenda aclara que `compose` y local sirven HTTP | Corregido |
| H7 | Una convención escrita en la leyenda y en la tabla: la flecha va del que inicia la llamada al que la atiende, y en la mensajería, hacia donde viaja el mensaje. C1 y C2 la cumplen (`rabbitmq → app`, `rabbitmq → notificaciones`) | Corregido |
| H8 | `C4DiagramsTest` falla ante un par origen–destino repetido, exige las dos flechas de publicar y recibir con el sentido del mensaje, exige «rechazar» en el catálogo y un color distinto, y comprueba que existe el comprobador de render. Se añadió [`scripts/docs/c4-render-check.html`](../scripts/docs/c4-render-check.html), que comprueba que **cada etiqueta de cada `Rel` aparece en el SVG**. La frase de `docs/28` §6 se reescribió con lo que cada comprobación hace y no hace | Corregido; el comprobador de render **no está en el CI** |
| H9 | Etiquetas y tabla alineadas (R1 «consulta y gestiona»; R5 «9090 interno / no publicado») | Corregido |
| H10 | Se probaron etiquetas más cortas; no cambió el resultado (la etiqueta se centra en una línea cuyo espacio decide el visor, y su ancho depende del ancho de la ventana). El comprobador de render lo **avisa** (no falla) | **No resuelto**: «Claves (JWKS)» en el C1 y «Consulta y gestiona sus reservas» en el C2 siguen tocando una caja a 1280 px |
| H11 | Se declaró la equivalencia en la tabla de elementos: la «Aplicación de reservas» es el servicio `reservations` y el artefacto `flight-reservations` | Corregido (por declaración, no por cambio de nombre) |

### Verificación

- **Renderizado:** los dos bloques se renderizaron con Mermaid 10.9.3, 11.4.1 y 11.12.0: C1 con **5 de 5** etiquetas dibujadas y C2 con **9 de 9**.
- **El comprobador detecta el defecto original:** con el documento anterior a la corrección devolvió «FALLA» («FALTA la etiqueta de app → rabbitmq»); con el corregido, «OK». Ese era el punto débil de la prueba anterior.
- **`C4DiagramsTest`** pasó de 7 a **9 pruebas**. Se rompió el documento a propósito de tres maneras (un par repetido, el catálogo sin «rechazar», una flecha de Notificaciones hacia el broker) y fallaron las tres pruebas correspondientes; restaurado, pasan.
- **Pruebas unitarias:** suite completa con **395 pruebas, 0 fallos** (`./mvnw -B -ntp -o test`). Las de integración no se repitieron: la etapa sólo cambió documentos, una página de comprobación y una prueba unitaria.
- **Las líneas citadas en las secciones 2 a 4 son las del archivo que se auditó**; tras la corrección ya no coinciden.

### Lo que sigue sin comprobarse

- GitHub y otros visores; el comprobador de render sólo se ejecutó a mano.
- Que el consumidor de referencia y un futuro Sistema de notificaciones no coincidan sobre la cola: es una regla de despliegue, no una comprobación. Mantener el sistema en el diagrama es una decisión confirmada; lo que dibuja sigue siendo un contrato, no código que corra aquí.
- La lectura por una persona ajena al proyecto (punto 10 del requerimiento).
- La causa de H1 se confirmó en 11.12.0; en 10.9.3 y 11.4.1 se confirmó que el síntoma desapareció.

