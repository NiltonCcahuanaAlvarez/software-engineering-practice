# ADR 0003 — Concurrencia optimista (`@Version`) expuesta como `ETag` / `If-Match` con 409

- **Estado:** Aceptada
- **Fecha de la decisión:** 2026-10-27 (versión en la base), 2026-11-01 (ETag e `If-Match` en la API)
- **Redactado:** 2026-11-09 (ADR retrospectivo)
- **Etapa de origen:** 04, 05 (locking) y 07 (cabeceras)
- **Documentos:** `docs/07-adaptador-http.md` («Decisiones y compatibilidad»), `README.md` («API implementada», «Concurrencia e idempotencia»)
- **Relacionados:** 0002 (columna `reserva.version`), 0004 (el otro motivo de 409), 0006 (el contrato 1.1.0 que lo introdujo), 0012 (propiedad de la reserva)
- **Custodia:** `ReservationControllerTest` (`etagCoversSharedDataAndResourceIdentityNotOnlyVersion`, `missingWeakWildcardAndMultipleEtagsAreRejectedBeforeUseCases`, `translatesIfMatchIntoExpectedVersionAndPreservesOwner`), `PostgresPersistenceIT` (`concurrentHttpCreatesReplayTheSameReservationAndConcurrentUpdatesReturnOneConflict`)

## Contexto

Dos clientes pueden modificar o cancelar la misma reserva a la vez; sin control, el último en escribir pisa al otro sin saberlo. La versión 1.0.0 del contrato pedía `revisionEsperada` en el cuerpo o la query. El requerimiento de la etapa 07 exigió usar `If-Match` y devolver **409** (no el 412 habitual de HTTP) ante un validador desactualizado.

## Decisión

`@Version` protege la raíz `Reserva`: Hibernate incluye la versión en el `UPDATE`, y un cambio solo en la colección de pasajeros también la incrementa. La API entrega un `ETag` en 201/200 y exige `If-Match` en PUT y DELETE. El ETag es un **hash opaco del DTO completo y de la identidad del recurso**, no solo de la versión. Se rechazan con 400 los tags ausentes, débiles, comodines o en lista. Un ETag desactualizado, o un escritor concurrente que gana, produce **409**. La versión leída tras validar el tag viaja al caso de uso y al `UPDATE`.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Bloqueo pesimista (`SELECT … FOR UPDATE`) | No hay registro de que se evaluara; el locking optimista era parte del requerimiento | Contención alta sobre las mismas reservas, que hoy no se ha medido |
| `revisionEsperada` en el cuerpo/query (contrato 1.0.0) | Sustituida por `If-Match` por requisito del requerimiento (cambio incompatible, contrato 1.1.0) | — |
| Responder 412 Precondition Failed | El requerimiento exigió 409 | Una versión mayor del contrato que pueda romper a los clientes |

## Consecuencias

**Mejora**
- Se evita la pérdida de actualizaciones: un PUT con un ETag viejo recibe 409 en lugar de sobrescribir (`PostgresPersistenceIT`, `ReservationControllerTest`).
- Un cambio en datos compartidos (por ejemplo, un pasajero) cambia el ETag aunque la versión de la reserva no cambie: el cliente no actúa sobre datos viejos.
- Cancelar dos veces con el ETag vigente es idempotente y no emite otro evento (`ReservationServiceTest`, `cancellationIsIdempotent…`).

**Empeora / deuda y riesgos aceptados**
- 409 **no es el código estándar** para este caso y se solapa con otro 409 (`CLAVE_IDEMPOTENCIA_UTILIZADA`, 0004): el cliente debe leer el campo `codigo` para distinguirlos.
- El cliente tiene que copiar el ETag completo, con comillas; los tags débiles y los comodines no se aceptan.
- El bloqueo protege la reserva, no el inventario: sobreventa, asientos y datos maestros concurrentes **no** están cubiertos (`README.md`, «Volumen y consultas»).
- Un GET no ahorra consultas: el ETag se calcula sobre un resultado leído fresco de PostgreSQL (0010).
