# ADR 0008 — Catálogo externo de ciudades como adaptador detrás de un puerto, con fallos clasificados

- **Estado:** Aceptada; **parcialmente reemplazada**: los timeouts y los reintentos pasaron a 0016 (la restricción «sin timeouts ni reintentos» se revirtió el 2026-11-07) y el orden «remoto primero» pasó a «caché primero» en 0010
- **Fecha de la decisión:** 2026-11-02
- **Redactado:** 2026-11-09 (ADR retrospectivo)
- **Etapa de origen:** 08
- **Documentos:** `docs/08-adaptador-rest-externo.md`, `docs/16-resiliencia.md` §10 y §11 · diagramas C4: [docs/28](../28-diagramas-c4.md)
- **Relacionados:** 0010 (caché sobre este puerto), 0012 (límites de respuesta), 0016 (resiliencia de esta dependencia), 0001 (puerto `AirportCatalog`)
- **Custodia:** `RestCityLookupClientTest`, `ExternalCityValidationTest` (`postChecksBothCitiesOnMissAndEmpty200MeansCityDoesNotExist`, `failureWithoutCacheIs503AndNeverPersistsAnUnvalidatedReservation`, `upstream401OnMissDoesNotBecomeAUserError`), `ConfiguredAirportCatalogTest`, `ArchitectureTest` (`domain` y `application` no importan HTTP)

## Contexto

Crear o modificar una reserva exige validar que cada aeropuerto exista. No hay proveedor elegido ni contrato real: la etapa trabajó con un contrato provisional (`GET /cities?airportCode=`). Las credenciales no pueden estar en el repositorio. Había que decidir qué significa cada respuesta del proveedor antes de que existiera.

## Decisión

El puerto `AirportCatalog` (`boolean exists(String)`) no cambia de firma. `RestCityLookupClient` lo implementa con `RestClient` (Apache HttpClient 5 con reintentos automáticos y redirecciones desactivados). El proveedor está **desactivado por defecto** (`reservations.airport-provider.enabled=false`); sin él rige un catálogo local configurado con `AIRPORT_CODES`. La política de respuestas: un **200 sin ciudad coincidente significa «no existe»** (el POST devuelve 400); un **4xx o 5xx, un fallo de transporte o una respuesta mal formada son errores técnicos**, que se traducen a 503 `CATALOGO_NO_DISPONIBLE` y **nunca** se confunden con una ciudad inexistente. Un semáforo limita las llamadas simultáneas (8 por instancia) sin esperar permiso. La URL y la credencial llegan por configuración externa.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Tratar un 404 como «ciudad inexistente» (contrato `GET /city/{code}` del requerimiento) | El repositorio usa `GET /cities?airportCode=`; allí un 404 puede ser una ruta equivocada (`docs/08`, `docs/16` §10.5) | Un contrato real del proveedor que defina el 404 |
| Aceptar la reserva si el proveedor falla | Permitiría reservas sobre aeropuertos no verificados | Una decisión de negocio explícita de operar degradado |
| Configurar timeouts y reintentos en esta etapa | Restricción de la etapa: no definir timeouts ni reintentos (revertida en 0016) | — (ya revertida) |
| Integrar disponibilidad y precios | No hay proveedor ni contrato: se dejó fuera para no inventar la integración | Un proveedor real con documentación |

## Consecuencias

**Mejora**
- El núcleo no conoce HTTP ni los DTO del proveedor; el proveedor se sustituye cambiando un adaptador y su configuración (`AirportProviderConfiguration`).
- Un fallo del proveedor no produce una ciudad «inexistente»: el cliente recibe 503, no un 400 engañoso, y no se guarda una reserva sin validar (`ExternalCityValidationTest.failureWithoutCacheIs503AndNeverPersistsAnUnvalidatedReservation`).

**Empeora / deuda y riesgos aceptados**
- **No existe un proveedor real**: el contrato (ruta, cabecera de autenticación, semántica de 404 y 429) es provisional (`docs/08`, «Pendiente para conectar una API real»).
- Un 4xx del proveedor, por ejemplo un 401 por credencial caducada, se muestra al usuario como 503 genérico: solo el `Kind` interno y las métricas lo distinguen.
- La concurrencia máxima es por instancia (8): no hay límite global.
- Sin timeouts, la etapa original dejaba que una llamada colgada retuviera un hilo y un permiso; ese riesgo se cerró recién en 0016.
