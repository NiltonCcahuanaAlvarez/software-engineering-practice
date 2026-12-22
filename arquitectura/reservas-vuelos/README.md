# API de reservas de vuelos con Java y Spring Boot

API REST para crear, consultar, modificar y cancelar reservas de vuelos, organizada con arquitectura hexagonal.

Es una práctica de mi formación autodidacta en arquitectura de software. Partí de un proyecto y un esquema de base de datos iniciales, y la desarrollé por etapas dirigiendo a una IA que generó gran parte del código y la documentación.

## Tecnologías

- Java 21, Spring Boot 3.5 y Maven
- PostgreSQL, Spring Data JPA y Flyway
- Spring Security con JWT
- Redis (caché opcional) y RabbitMQ (mensajería opcional)
- Resilience4j, Prometheus y Grafana
- JUnit, ArchUnit, Testcontainers y Docker

## Arquitectura

| Capa | Responsabilidad |
|---|---|
| `domain` | Reglas del negocio, sin depender de Spring |
| `application` | Casos de uso y puertos de entrada y salida |
| `infrastructure` | Adaptadores: REST, base de datos, caché, mensajería y seguridad |

`ArchitectureTest` comprueba que las capas respeten estas dependencias.

## Endpoints

| Método | Ruta | Acción |
|---|---|---|
| POST | `/api/v1/reservas` | Crear una reserva |
| GET | `/api/v1/reservas` | Listar reservas |
| GET | `/api/v1/reservas/{id}` | Consultar una reserva |
| PUT | `/api/v1/reservas/{id}` | Modificar una reserva |
| DELETE | `/api/v1/reservas/{id}` | Cancelar una reserva |

## Decisiones principales

- **Idempotencia:** repetir la misma solicitud con la misma clave no crea otra reserva.
- **Concurrencia optimista:** `ETag` e `If-Match` evitan sobrescribir cambios ajenos.
- **Outbox transaccional:** la reserva y su evento se guardan en la misma transacción.
- **Resiliencia:** plazos, reintentos limitados y circuit breaker para los servicios externos.

El detalle está en los [registros de decisiones](docs/adr/README.md).

## Cómo ejecutarlo

Requiere Java 21 y Docker Desktop. En PowerShell, desde esta carpeta:

```powershell
.\scripts\docker-dev.ps1 Run
```

Las reservas exigen un JWT válido de un proveedor de identidad, que no está incluido.

## Pruebas

```powershell
# Unitarias y de arquitectura, sin Docker
.\mvnw.cmd test

# También las de integración, con Docker
.\mvnw.cmd -Pintegration clean verify
```

La ejecución de `test` del 22/12/2026 terminó con 395 pruebas correctas.

## Documentación

- [Diagramas C4](docs/28-diagramas-c4.md)
- [Contrato OpenAPI](docs/api/openapi.yaml)
- [Historial por etapas](docs/00-historial.md)

## Limitaciones

- Es una práctica y no se ha usado en producción.
- No incluye proveedor de identidad, pagos ni envío real de notificaciones.
- No incluye datos de ejemplo.