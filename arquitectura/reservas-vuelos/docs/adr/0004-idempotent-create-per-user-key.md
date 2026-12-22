# ADR 0004 — Creación idempotente: clave del cliente única por usuario, con reproducción de la misma solicitud

- **Estado:** Aceptada
- **Fecha de la decisión:** 2026-10-27 (clave global), 2026-11-03 (única por usuario, V3), 2026-11-07 (reproducción, etapa 17 H4)
- **Redactado:** 2026-11-09 (ADR retrospectivo; recoge la evolución de la decisión en tres pasos)
- **Etapa de origen:** 05, 12 y 17
- **Documentos:** `README.md` («Concurrencia e idempotencia», «API implementada»), `docs/17-auditoria-resiliencia.md` (hallazgo H4)
- **Relacionados:** 0003 (otro motivo de 409), 0012 (su enmienda de la etapa 17 ya recoge este cambio), 0016 (los 503 con `Retry-After` hacen que algunos clientes reintenten solos)
- **Custodia:** `PostgresPersistenceIT` (`repeatedKeyReplaysTheSameReservationAndNeverCreatesAnotherButADifferentRequestConflicts`, `concurrentHttpCreatesReplayTheSameReservationAndConcurrentUpdatesReturnOneConflict`), `ReservationServiceTest` (`losingTheRaceToAnIdenticalRequestReplaysTheWinnerAndALosingDifferentOneConflicts`), restricción `uq_reserva_idempotency` (V3)

## Contexto

Un POST puede fallar **después** del commit (corte de red, despliegue, 503): el cliente no sabe si la reserva existe. Si reintenta con otra clave, la duplica; si la clave se repetía, antes recibía 409 sin poder recuperar la reserva. Además algunos clientes (Apache HttpClient 5) reintentan solos los 503 con `Retry-After`, también los POST (`README.md`). Nadie debe poder interferir con las claves de otro usuario.

## Decisión

La creación exige `Idempotency-Key`, generada por el cliente. La unicidad es **`(usuario_id, idempotency_key)`** en la base de datos (`V3`). Con la misma clave: la **misma solicitud** (mismo itinerario y mismo conjunto de pasajeros) devuelve la reserva existente —mismo `Location` y mismo ETag— sin consultar el catálogo, sin escribir y sin emitir otro evento; una solicitud **distinta** devuelve 409 `CLAVE_IDEMPOTENCIA_UTILIZADA`. La reproducción devuelve el **estado actual** de la reserva, no una copia de la primera respuesta. La restricción de la base de datos es la garantía final ante solicitudes simultáneas: la perdedora recibe la reserva ganadora.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Clave global (`UNIQUE(idempotency_key)`, etapa 05) | Un usuario podía bloquear o interferir con la clave de otro; reemplazada por la clave por usuario (V3) | — |
| Rechazar siempre la clave repetida con 409 (etapa 05 y 12) | El cliente no recuperaba su reserva; reemplazada por la reproducción (H4) | — |
| Guardar y devolver una copia de la primera respuesta | Exige guardar respuestas; se prefirió devolver el estado actual | Que un contrato exija bytes idénticos entre reintentos |
| Deduplicar por contenido (sin clave) | No se evaluó formalmente | Clientes que no puedan generar claves |

## Consecuencias

**Mejora**
- Un cliente que perdió la respuesta puede reintentar sin duplicar, incluidos los reintentos automáticos de 503 (`PostgresPersistenceIT`).
- La reproducción no depende del catálogo: funciona aunque esté caído y aunque el vuelo ya haya salido (`ReservationServiceTest.aReplayStillWorksAfterTheFlightDepartedBecauseNothingIsRevalidated`).
- Dos usuarios pueden usar la misma clave sin interferir (`PostgresPersistenceIT.identityPassengerGrantsAndIdempotencyAreScopedToUser`).

**Empeora / deuda y riesgos aceptados**
- «Misma solicitud» significa mismo itinerario y mismos pasajeros: cualquier otro campo no cuenta.
- Si la reserva se modificó con un PUT, repetir el POST original da 409, no la reserva modificada.
- Las claves **no caducan**: la restricción vive con la fila de la reserva.
- Se mantiene 409 para dos causas distintas (ETag viejo, clave reutilizada): el cliente debe leer `codigo` (0003).
