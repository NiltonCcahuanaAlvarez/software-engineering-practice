# ADR 0027 — Parseo JSON estricto en la API y errores sin mensajes internos

- **Estado:** Aceptada
- **Fecha de la decisión:** 2026-11-01
- **Redactado:** 2026-11-09 (ADR retrospectivo, escrito al remediar el hallazgo H12 de `docs/27`)
- **Etapa de origen:** 07
- **Documentos:** `docs/07-adaptador-http.md` (configuración de Jackson), `README.md` («API implementada»)
- **Relacionados:** 0006 (los identificadores son cadenas en el contrato), 0003 (400 por `If-Match` inválido), 0012 (no se exponen mensajes de excepción), 0018 (los errores inesperados registran solo el tipo)
- **Custodia:** `ReservationControllerTest.invalidBodiesNeverReachPorts` (campo extra, número o booleano donde va una cadena, cuerpo vacío o roto), `RestJsonConfiguration`, propiedades `spring.jackson.*` y `server.error.*`

## Contexto

El contrato (0006) declara los identificadores, los importes y la revisión como **cadenas**. Con la configuración por omisión de Jackson, un cliente que enviara `1` en lugar de `"1"` se aceptaría convertido en silencio, y un campo mal escrito se ignoraría sin avisar: el servidor guardaría una reserva distinta de la que el cliente cree haber pedido. Por otro lado, los mensajes por omisión de Spring pueden filtrar rutas, tipos o fragmentos de la entrada.

## Decisión

Los cuerpos de la API se deserializan de forma **estricta**: `spring.jackson.deserialization.fail-on-unknown-properties=true` (un campo desconocido es un error) y `spring.jackson.mapper.allow-coercion-of-scalars=false`, reforzado por `RestJsonConfiguration`, que hace fallar la conversión de números y booleanos a texto. Todo cuerpo inválido produce **400 `SOLICITUD_INVALIDA`** en formato `problem+json` antes de llegar a un puerto. Las respuestas de error no llevan mensajes de excepción ni trazas: `server.error.include-message=never` y `server.error.include-stacktrace=never`.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Jackson por omisión (ignorar campos desconocidos, convertir escalares) | Los identificadores son cadenas y no deben convertirse en silencio (`RestJsonConfiguration`: «no convertir números/booleanos silenciosamente») | — |
| Ignorar solo los campos desconocidos | No se registró por qué se prefirió rechazarlos; `docs/07` fija el valor sin discusión | Un requisito de compatibilidad hacia adelante con clientes más nuevos |
| Mensajes de error detallados | Pueden filtrar detalles internos; se prefirió un `codigo` estable y el detalle en el log | Un entorno de desarrollo cerrado |

## Consecuencias

**Mejora**
- Un campo mal escrito o un tipo equivocado falla con 400 en lugar de guardar una reserva distinta de la pedida (`ReservationControllerTest.invalidBodiesNeverReachPorts` cubre 11 cuerpos, entre ellos `"extra":true` y `"usuarioId":1`).
- Una respuesta de error nunca lleva un mensaje de excepción ni una traza.

**Empeora / deuda y riesgos aceptados**
- **Sin compatibilidad hacia adelante en las peticiones**: un cliente que añada un campo que este servidor aún no conoce recibe 400. Un despliegue gradual debe actualizar primero el servidor.
- Un cliente que enviaba los identificadores como números dejó de funcionar al pasar el contrato a 1.1.0 (cambio incompatible, 0006).
- El 400 solo dice `SOLICITUD_INVALIDA`: diagnosticar qué campo falló exige mirar el detalle opcional del `ProblemDetail` o los logs, no el mensaje.
- Las propiedades `server.error.*` y `spring.jackson.*` no tienen una prueba que las custodie directamente: lo hace `ReservationControllerTest` de forma indirecta.
