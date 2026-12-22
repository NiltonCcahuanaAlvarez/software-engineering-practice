package com.example.reservations.infrastructure.security;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
@Configuration(proxyBeanMethods = false) @Profile("prod")
public class ProductionSecurityGuard {
    @Bean org.springframework.beans.factory.SmartInitializingSingleton verifyRuntimeDatabasePrivileges(org.springframework.jdbc.core.JdbcTemplate jdbc) {
        return () -> {
            Boolean elevated = jdbc.queryForObject("SELECT rolsuper OR rolcreaterole OR rolcreatedb FROM pg_roles WHERE rolname=current_user", Boolean.class);
            Boolean canAlterAudit = jdbc.queryForObject("SELECT has_table_privilege(current_user, 'reservation_security_audit', 'UPDATE') OR has_table_privilege(current_user, 'reservation_security_audit', 'DELETE') OR has_table_privilege(current_user, 'reservation_security_audit', 'TRUNCATE') OR has_schema_privilege(current_user, current_schema(), 'CREATE')", Boolean.class);
            if (Boolean.TRUE.equals(elevated) || Boolean.TRUE.equals(canAlterAudit))
                throw new IllegalStateException("El rol de ejecución tiene privilegios excesivos");
        };
    }
    public ProductionSecurityGuard(Environment env, SecuritySettings security) {
        if (security.issuer().isBlank()) throw new IllegalStateException("Producción requiere identidad configurada");
        String url = env.getRequiredProperty("spring.datasource.url");
        if (!url.contains("sslmode=verify-full")) throw new IllegalStateException("PostgreSQL requiere TLS verify-full en producción");
        // Auditoría O-02: Flyway escribe la URL JDBC en el log de arranque y sólo oculta password=; sslpassword=, user= y el resto
        // de credenciales quedaban en claro. Las credenciales van en las propiedades del DataSource, nunca en la cadena.
        if (url.matches("(?is).*[?&;](user|password|sslpassword|sslkeypassword|passphrase)=.*"))
            throw new IllegalStateException("La URL JDBC no debe llevar credenciales: usar spring.datasource.username/password");
        // Auditoría O-12: los valores por omisión son los de desarrollo y harían que los logs y las métricas de producción
        // dijeran "local"/"dev" sin que nadie lo notara, y que el mismo usuario tuviera un actorRef distinto en cada instancia.
        String environment = env.getProperty("ENVIRONMENT", "");
        if (environment.isBlank() || environment.equalsIgnoreCase("local")) throw new IllegalStateException("Producción requiere ENVIRONMENT (distinto de local)");
        if (env.getProperty("SERVICE_VERSION", "").isBlank()) throw new IllegalStateException("Producción requiere SERVICE_VERSION");
        if (env.getProperty("reservations.security.actor-ref-key", "").length() < 32)
            throw new IllegalStateException("Producción requiere reservations.security.actor-ref-key de al menos 32 caracteres");
        if (env.getProperty("MANAGEMENT_ADDRESS", "").isBlank())
            throw new IllegalStateException("Producción requiere declarar MANAGEMENT_ADDRESS (el puerto de gestión no se publica fuera de la red interna)");
        String password = env.getRequiredProperty("spring.datasource.password");
        if (password.isBlank() || password.equals("reservations_dev")) throw new IllegalStateException("No usar credenciales locales en producción");
        if (env.getRequiredProperty("spring.datasource.username").equals(env.getRequiredProperty("spring.flyway.user")))
            throw new IllegalStateException("Separar usuario de ejecución y migraciones");
        if (env.getProperty("reservations.airport-provider.enabled", Boolean.class, false)
                && !env.getRequiredProperty("reservations.airport-provider.base-url").startsWith("https://"))
            throw new IllegalStateException("Proveedor requiere HTTPS en producción");
        if (env.getProperty("reservations.airport-cache.redis-enabled", Boolean.class, false)
                && (!env.getProperty("spring.data.redis.ssl.enabled", Boolean.class, false)
                || env.getProperty("spring.data.redis.password", "").isBlank()))
            throw new IllegalStateException("Redis requiere TLS y credenciales en producción");
    }
}
