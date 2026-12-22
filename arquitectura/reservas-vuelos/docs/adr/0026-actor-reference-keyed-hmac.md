# ADR 0026 — Referencia de actor en logs y límites: HMAC-SHA-256 con clave de configuración

- **Estado:** Aceptada. **Reemplaza en parte a 0012**: allí la referencia era un SHA-256 de la identidad y la IP, y la lista de exigencias de `prod` era más corta
- **Fecha de la decisión:** 2026-11-07
- **Redactado:** 2026-11-09 (ADR retrospectivo, escrito al remediar el hallazgo H2 de `docs/27`)
- **Etapa de origen:** 19 (diseño), 20 (auditoría) y 21 (implementación)
- **Documentos:** `docs/19-observabilidad.md` §0.1 y §3.3, `docs/20-auditoria-observabilidad.md`, `docs/27-auditoria-adr.md` (H2)
- **Relacionados:** 0012 (lo que reemplaza en parte), 0018 (los logs donde aparece), 0023 (`prod` falla cerrado), 0020 (otra exigencia de `prod`)
- **Custodia:** `RequestSafetyFilterAccessLogTest.theActorReferenceIsAKeyedHashSoItCannotBeReversedWithADictionary`, `ActorRefs`, `ProductionSecurityGuard`

## Contexto

Los logs de acceso y el límite de peticiones por identidad necesitan una referencia estable del actor para agrupar y contar, pero el `sub` del token identifica a una persona y no puede escribirse. La primera versión usaba `SHA-256(emisor|sub)` **sin sal** (`docs/19` §0.1): con un `sub` corto o conocido —un número, un email— se invierte con un diccionario. Hay varias instancias posibles y reinicios, y el sistema no tiene un lugar propio donde guardar una tabla de seudónimos.

## Decisión

La referencia es un **HMAC-SHA-256** de `emisor|sub` con una clave de configuración (`reservations.security.actor-ref-key`). El HMAC completo es la clave del límite de peticiones; en los logs se escriben solo sus **12 primeros caracteres hexadecimales** (`actorRef`). Sin clave configurada, el proceso genera una **al azar** (32 bytes) y avisa al arrancar: la referencia es segura pero **cambia entre reinicios e instancias**. En el perfil `prod`, `ProductionSecurityGuard` exige una clave de **al menos 32 caracteres**. La tabla de auditoría de escrituras (`reservation_security_audit`, 0012) guarda el actor vinculado, no esta referencia.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| `SHA-256` sin sal (la versión original) | Se invierte con un diccionario si el `sub` es corto o conocido (`docs/19` §0.1) | — |
| Escribir el `sub` en claro | Identifica a una persona en cada línea de log | — |
| Solo una clave aleatoria por proceso, sin configuración | La referencia no sirve para seguir a un actor entre instancias ni reinicios | — (es el modo degradado cuando falta la clave) |
| Una tabla de seudónimos en la base de datos | No se evaluó formalmente; añade una consulta por petición | Que haga falta revertir un seudónimo a una persona de forma controlada |

## Consecuencias

**Mejora**
- La referencia no se puede reconstruir con un diccionario sin la clave (`RequestSafetyFilterAccessLogTest.theActorReferenceIsAKeyedHashSoItCannotBeReversedWithADictionary`).
- Se puede agrupar y limitar por actor sin escribir su identidad; `prod` se niega a arrancar sin clave (`ProductionSecurityGuard`).

**Empeora / deuda y riesgos aceptados**
- Hay un **secreto más que gestionar**: rotar la clave rompe la continuidad de las referencias en los logs históricos.
- Sin clave la referencia **no es estable**: cada instancia y cada reinicio produce otra (el aviso `actor-ref-key no está configurada` lo registra), y los contadores del límite de peticiones (que ya eran por instancia, 0012) se reinician con cada clave nueva.
- Doce caracteres hexadecimales son **48 bits**: sirven para agrupar en un log, no para identificar sin ambigüedad.
- Sigue siendo un **seudónimo, no anónimo**: quien tenga la clave y una lista de `sub` puede reconstruir la correspondencia (0012 ya lo advertía para la versión anterior).
