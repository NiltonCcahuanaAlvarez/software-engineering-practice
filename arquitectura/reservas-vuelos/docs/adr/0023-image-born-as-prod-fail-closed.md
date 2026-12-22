# ADR 0023 — La imagen nace con el perfil `prod`: olvidar la configuración es un error de arranque

- **Estado:** Aceptada. **Reemplaza la decisión inicial de la etapa 22** («la imagen arranca sin perfil»)
- **Fecha de la decisión:** 2026-11-09
- **Redactado:** 2026-11-09
- **Etapa de origen:** 23 (hallazgo H3 de la auditoría de la imagen)
- **Documentos:** `docs/23-auditoria-imagen.md` (H3, §9), `docs/22-dockerfile.md` §0 y §3
- **Relacionados:** 0022 (la imagen), 0012 (qué exige `prod`), 0020 (`MANAGEMENT_ADDRESS` obligatoria en `prod`)
- **Custodia:** `ProductionSecurityGuard`, `Dockerfile` (`ENV SPRING_PROFILES_ACTIVE=prod`); **no hay prueba automatizada**: se comprobó a mano (`docker run flight-reservations:local` sin variables termina con código 1)

## Contexto

La primera versión de la imagen no fijaba perfil. La auditoría midió que, sin `SPRING_PROFILES_ACTIVE=prod`, arrancaba `healthy` en 21 s con valores de desarrollo —contraseña de base `reservations_dev` por omisión, `ENVIRONMENT=local`, sin clave de `actorRef` (solo un aviso), HTTP sin TLS— y **nada se negaba**: las protecciones de `ProductionSecurityGuard` solo existen bajo `@Profile("prod")`. Una imagen se publica en un registro y deja de estar bajo control de quien la construyó.

## Decisión

`ENV SPRING_PROFILES_ACTIVE=prod` en la imagen. Con `prod`, el arranque exige emisor OIDC, TLS de entrada con un keystore montado, PostgreSQL con `sslmode=verify-full`, usuarios de ejecución y de migración distintos, `ENVIRONMENT`, una clave de `actorRef` de al menos 32 caracteres y `MANAGEMENT_ADDRESS` declarada. El desarrollo local lo sobrescribe a propósito (`compose.yaml`: `SPRING_PROFILES_ACTIVE: compose`). `SERVICE_VERSION` sale del `--build-arg VERSION`, de modo que cada imagen dice qué versión es sin que el despliegue lo recuerde.

### Alternativas descartadas

| Alternativa | Por qué se descartó | Qué la volvería a poner sobre la mesa |
| --- | --- | --- |
| Imagen sin perfil (decisión original) | Arranca con valores de desarrollo y nada se niega (H3) | — |
| Validar los mínimos de `prod` también en el perfil por omisión | La auditoría la ofreció junto a la elegida (`docs/23` H3); no se registró por qué se prefirió activar `prod` por defecto | Querer que `default` también falle cerrado |
| Perfil intermedio (TLS terminado fuera, resto de `prod`) | No existe; 0012 dice que debe diseñarse y probarse con proxies confiables | Desplegar en una plataforma que termina el TLS |

## Consecuencias

**Mejora**
- Medido: la imagen sin variables **no arranca**: `exit=1` con «Could not load store from '${TLS_KEYSTORE}'»; con el perfil `compose` y la base disponible arranca (`docs/23` §9).
- Olvidar una variable obligatoria es un error de arranque con mensaje, no un modo degradado silencioso.

**Empeora / deuda y riesgos aceptados**
- **Una plataforma que termina el TLS por fuera no puede usar `prod` tal cual**: la aplicación exige TLS en el puerto de la API. Es la limitación más importante y no tiene perfil alternativo todavía.
- Cada despliegue debe aportar más de diez variables y un keystore (`docs/22` §4); quien solo quiere probar la imagen debe saber que tiene que sobrescribir el perfil.
- La verificación es manual: si alguien quita el `ENV` del `Dockerfile`, **ninguna prueba falla**.
