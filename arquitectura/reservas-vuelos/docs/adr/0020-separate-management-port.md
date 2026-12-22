# ADR 0020 — Puerto de gestión separado de la API, protegido por la red y no por un token

- **Estado:** Aceptada. **Reemplaza en parte a 0012**: allí `/actuator/**` exigía `operations:read` y la salud mínima era anónima en el puerto de la API
- **Fecha de la decisión:** 2026-11-07
- **Redactado:** 2026-11-09 (ADR retrospectivo)
- **Etapa de origen:** 19 (diseño en `docs/19` §7.1; remediado en 20 y 21)
- **Documentos:** `docs/19-observabilidad.md` §7.1, `docs/21-implementacion-observabilidad.md`, `docs/22-dockerfile.md` · diagramas C4: [docs/28](../28-diagramas-c4.md)
- **Relacionados:** 0012 (modelo de acceso que esto modifica), 0021 (Prometheus recolecta por este puerto), 0022 (la imagen no expone el 9090), 0023 (perfil `prod`)
- **Custodia:** `ObservabilityIT.managementPortServesHealthAndMetricsWithoutATokenAndNothingElse`, `ManagementSecurityConfiguration`, `ProductionSecurityGuard` (exige declarar `MANAGEMENT_ADDRESS` en `prod`), `ApplicationPropertiesTest.healthProbesAreEnabledOutsideKubernetes`

## Contexto

Con Actuator en el puerto de la API, `/actuator/prometheus` exigía el scope `operations:read`, y **Prometheus no tiene cómo conseguir un JWT**. El sistema no incluye un emisor de tokens (0012). Sin acceso a las métricas no hay alertas (0021). Hacer público el endpoint de métricas en el puerto de la API expondría información operativa a Internet.

## Decisión

Actuator escucha en **su propio puerto** (`management.server.port=${MANAGEMENT_PORT:9090}`) y, por omisión, **solo en `127.0.0.1`** (`management.server.address=${MANAGEMENT_ADDRESS:127.0.0.1}`). En ese puerto una cadena de seguridad propia (`ManagementSecurityConfiguration`) permite **sin token** únicamente `GET /actuator/health`, `/actuator/health/**` y `/actuator/prometheus` y **niega todo lo demás**. El límite es la red: el puerto no se publica fuera de la red interna. En la cadena del puerto de la API, `/actuator/**` exige `operations:read` **salvo** `GET /actuator/health`, `/actuator/health/liveness` y `/actuator/health/readiness`, que son anónimas (`SecurityConfiguration`); hoy esas rutas no se sirven en ese puerto (404, medido), de modo que la regla es una red de seguridad latente. En `prod`, `ProductionSecurityGuard` exige que `MANAGEMENT_ADDRESS` esté declarada, de modo que abrirlo sea una decisión consciente. Las sondas de liveness y readiness se habilitan explícitamente (`management.endpoint.health.probes.enabled=true`) porque Spring Boot solo las activa por sí mismo dentro de Kubernetes.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Mismo puerto, `operations:read` (0012) | Prometheus no puede obtener un JWT | Un emisor de tokens de servicio y un recolector que lo use |
| Autenticación básica o mTLS para el recolector | No evaluado formalmente; añade secretos que rotar | Un entorno donde la red no sea de confianza |
| Métricas abiertas en el puerto de la API | Expone datos operativos a quien llegue a la API | — |

## Consecuencias

**Mejora**
- Prometheus recolecta sin credenciales y el puerto de la API sigue sin exponer `/actuator/**` sin token (`ObservabilityIT.managementPortServesHealthAndMetricsWithoutATokenAndNothingElse`).
- Medido en el contenedor: `127.0.0.1:9090` desde el anfitrión sin conexión y desde otro contenedor `Connection refused`; la salud responde por dentro (`docs/23` §6).

**Empeora / deuda y riesgos aceptados**
- **La seguridad pasa a ser una decisión de red, no de aplicación**: si alguien publica el 9090, cualquiera lee las métricas. No llevan datos personales (etiquetas acotadas, `docs/19` §4.4), pero sí información operativa.
- Para que otro contenedor recolecte hay que poner `MANAGEMENT_ADDRESS=0.0.0.0`: desde entonces cualquier contenedor de esa red alcanza `/actuator/prometheus` (el servicio `reservations` de `compose.yaml` lo hace y no publica el puerto).
- La salud **ya no se sirve en el puerto de la API** (responde 404 allí, medido): el balanceador debe apuntar al puerto de gestión.

> **Corrección (etapa 27, 2026-11-09):** decía que `/actuator/**` conserva `operations:read` en el puerto de la API; la salud es anónima en esa cadena, y quedaría pública si los puertos se volvieran a unir (H6).
