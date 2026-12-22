# ADR 0001 — Arquitectura hexagonal en un solo módulo, custodiada por ArchUnit

- **Estado:** Aceptada
- **Fecha de la decisión:** 2026-10-27 (estructura inicial y primeras reglas ArchUnit); ajustada el 2026-11-01 al mover los puertos a `application` y los adaptadores a `infrastructure`
- **Redactado:** 2026-11-09 (ADR retrospectivo, reconstruido del código y de los documentos de diseño)
- **Etapa de origen:** 02 y 03 (los archivos de las etapas no están en este repositorio); 07 para el traslado de paquetes
- **Documentos:** `README.md` («Cambios respecto al proyecto recibido»), `docs/07-adaptador-http.md` («Decisiones y compatibilidad»)
- **Relacionados:** complementa 0010, 0012, 0013 y 0016 (cada uno añade un adaptador o una regla); las reglas de 0018 se apoyan en ésta
- **Custodia:** `ArchitectureTest` (ArchUnit, 13 reglas)

## Contexto

El código recibido tenía `domain` con puertos y servicios sin implementaciones (`README.md`). El sistema es **un único desplegable**: una sola JVM con todos los adaptadores (REST, JPA, catálogo HTTP, Redis, RabbitMQ). Con el tiempo se fueron sumando dependencias de infraestructura (Spring Security, JPA, Resilience4j, Micrometer) y se quería que el núcleo de reglas de negocio siguiera pudiéndose probar sin base de datos ni Docker. El requerimiento fijó la arquitectura hexagonal con separación por paquetes dentro de un solo módulo Maven.

## Decisión

Tres paquetes bajo `com.example.reservations`: `domain` (modelo y excepciones, sin Spring ni JPA), `application` (puertos de entrada y salida y servicios) e `infrastructure` (adaptadores de entrada y salida, configuración, seguridad, logging, observabilidad y resiliencia). Un solo módulo Maven, `flight-reservations`. Los casos de uso se componen en `infrastructure.config`. La dirección de las dependencias la comprueba `ArchitectureTest` con 13 reglas, entre ellas: `domain_is_pure`, `application_is_pure`, `jpa_does_not_escape`, `web_stays_in_infrastructure`, `controllers_use_input_ports_only`, `broker_stays_outside_core`, `security_stays_outside_core`, `resilience_stays_outside_core` y `domain_neither_logs_nor_measures`.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Capas clásicas (controller → service → repository) con entidades JPA en todo el código | No hubo una evaluación formal registrada: el requerimiento fijó hexagonal | Que no haga falta sustituir adaptadores y el costo de los mapeadores supere al valor del aislamiento |
| Varios módulos Maven (núcleo, adaptadores, aplicación) | El requerimiento fijó un solo módulo; la frontera se defiende con pruebas | Un segundo desplegable (por ejemplo, extraer el consumidor de notificaciones, previsto como posible en 0015) o reglas ArchUnit que se rompen una y otra vez |

## Consecuencias

**Mejora**
- `domain` y `application` se prueban sin Spring, JPA ni Docker: `ReservationServiceTest` y `ListReservationsServiceTest` corren con `./mvnw test` (`./mvnw test` ejecutó 375 pruebas unitarias en 1 min 38 s medidos).
- Un adaptador se reemplaza sin tocar el núcleo: la etapa 10 pasó de `RemoteFirstAirportCatalog` a `CachingAirportCatalog` conservando la firma del puerto `AirportCatalog` (0010).
- Una violación rompe el build: `ArchitectureTest` corre con `./mvnw test`; los workflows de CI (0024, **sin ejecutar todavía en GitHub**) lo ejecutan en los trabajos `unit` y `test`.

**Empeora / deuda y riesgos aceptados**
- Más código: entidades JPA distintas de los registros del dominio y mapeadores (`PersistenceMapper`, `ReservationHttpMapper`). Cada preocupación nueva de infraestructura exige un puerto o una regla: en la etapa 21 hubo que crear el puerto `LogContext` para que `application` no tocara el MDC.
- La frontera la hacen cumplir las pruebas, no el compilador: una clase en el paquete equivocado compila. Las reglas dependen de nombres de paquete y de sufijos (`Controller`).
- Fuga aceptada: `application` puede usar la API de SLF4J (`application_logs_only_through_the_slf4j_api`).
- El conjunto de reglas crece con cada etapa (de las primeras a 13) y hay que mantenerlo.

> **Corrección (etapa 27, 2026-11-09):** citaba un conteo de pruebas que ya cambió (H15) y describía el comportamiento del CI como ya comprobado (H9).
