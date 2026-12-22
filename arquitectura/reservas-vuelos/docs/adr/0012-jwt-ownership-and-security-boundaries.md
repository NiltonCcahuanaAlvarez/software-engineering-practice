# ADR 0012 — JWT, propiedad de reservas y límites de seguridad

Fecha: 2026-11-03. Estado: implementado con dependencias de despliegue pendientes. **Parcialmente reemplazado:** la ausencia de timeouts y reintentos del catálogo por [ADR 0016](0016-resilience-per-dependency-circuit-breaker-retry-fallback.md); la regla «requestId generado por el servidor» por [ADR 0018](0018-structured-ecs-logging-with-correlation.md); el acceso a Actuator y a la salud mínima anónima en el puerto de la API por [ADR 0020](0020-separate-management-port.md); la referencia de actor SHA-256 de los logs por [ADR 0026](0026-actor-reference-keyed-hmac.md) (HMAC con clave) y la lista de exigencias de `prod` de «Protección en reposo y perfiles», que hoy es más larga, por [ADR 0023](0023-image-born-as-prod-fail-closed.md).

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

## Enmienda — etapa 17, hallazgo H4 (2026-11-07)

La afirmación "la misma clave por el mismo usuario sigue devolviendo 409 incluso con otro body; no hay replay de respuesta" **queda sustituida**. Un cliente que perdía la respuesta de un POST (corte de red, despliegue, 503 tras el commit) no podía recuperar su reserva y, si reintentaba con otra clave, la duplicaba; además los 503 llevan `Retry-After` y algunos clientes HTTP los reintentan solos.

Ahora, para el mismo usuario y la misma clave: la **misma solicitud** (mismo itinerario y mismo conjunto de pasajeros) devuelve la reserva existente, sin consultar el catálogo, sin escribir y sin emitir otro evento; una solicitud **distinta** devuelve 409 `CLAVE_IDEMPOTENCIA_UTILIZADA`. La reproducción devuelve el estado *actual* de la reserva (no una copia de la primera respuesta): si se modificó con un PUT, repetir el POST original da 409; si se canceló, devuelve la reserva cancelada. La unicidad `(usuario_id, idempotency_key)` en base de datos sigue siendo la garantía final ante solicitudes simultáneas, y la perdedora de la carrera recibe la reserva ganadora. Otro usuario sigue pudiendo usar la misma clave sin interferir. Se habilita además `server.shutdown=graceful`.

> Vista arquitectónica de lo que este ADR decide: [docs/28-diagramas-c4.md](../28-diagramas-c4.md) (enlace añadido en la etapa 28; el resto del ADR no cambió).
