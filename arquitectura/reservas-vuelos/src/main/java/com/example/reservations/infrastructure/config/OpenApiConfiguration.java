package com.example.reservations.infrastructure.config;
import com.example.reservations.infrastructure.adapter.in.rest.ApiProblem;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.*;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.*;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.*;
import java.util.List;
@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {
    @Bean OpenAPI reservationOpenApi() {
        Components components = new Components();
        ModelConverters.getInstance().readAll(ApiProblem.class).forEach(components::addSchemas);
        components.addResponses("SolicitudInvalida", error("Datos, parámetros, JSON o cabeceras inválidos; usuario o aeropuerto desconocido. HTTP 400."));
        components.addResponses("NoEncontrado", error("Reserva, itinerario o pasajero inexistente. HTTP 404."));
        components.addResponses("Conflicto", error("CLAVE_IDEMPOTENCIA_UTILIZADA, REVISION_DESACTUALIZADA o RESERVA_CANCELADA. HTTP 409."));
        components.addResponses("ErrorServicio", error("Error de protocolo HTTP, error interno o indisponibilidad. No incluye mensajes internos."));
        components.addSecuritySchemes("bearerAuth", new io.swagger.v3.oas.models.security.SecurityScheme()
                .type(io.swagger.v3.oas.models.security.SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")
                .description("JWT firmado: iss, aud, exp y sub obligatorios. Scopes reservations:read para GET y reservations:write para escrituras. Identidad vinculada en PostgreSQL."));
        return new OpenAPI().openapi("3.0.3")
                .info(new Info().title("API de reservas de vuelos").version("1.4.0")
                        .description("API protegida por JWT y propiedad de reserva. UsuarioId debe coincidir con la identidad vinculada; listados restringidos al propietario. Pasajeros requieren permiso explícito. Idempotency-Key es única por usuario. DTOs propios, UTC, importes decimales, ETag/If-Match. Máximo 9 pasajeros y body 64 KiB por defecto. No-store en respuestas sensibles."))
                .addSecurityItem(new io.swagger.v3.oas.models.security.SecurityRequirement().addList("bearerAuth"))
                .servers(List.of(new Server().url("/api/v1"))).components(components);
    }
    private ApiResponse error(String description) {
        return new ApiResponse().description(description).content(new Content().addMediaType("application/problem+json",
                new MediaType().schema(new Schema<>().$ref("#/components/schemas/ErrorResponse"))));
    }
    @Bean OpenApiCustomizer relativeReservationPaths() {
        return api -> {
            Paths paths = new Paths();
            api.getPaths().forEach((path, item) -> paths.addPathItem(
                    path.startsWith("/api/v1/") ? path.substring("/api/v1".length()) : path, item));
            api.setPaths(paths);
            api.setOpenapi("3.0.3");
            // swagger-core interpreta ejemplos decimales como números; preservar escala contractual.
            Schema<?> price = api.getComponents().getSchemas().get("PrecioResponse");
            price.getProperties().get("importe").setExample("150.00");
            api.getPaths().values().forEach(item -> item.readOperations().forEach(operation -> {
                operation.getResponses().addApiResponse("401", error("Token ausente o inválido")
                        .addHeaderObject("WWW-Authenticate", new io.swagger.v3.oas.models.headers.Header().schema(new StringSchema().example("Bearer"))));
                operation.getResponses().addApiResponse("403", error("Scope insuficiente, identidad no vinculada o usuarioId incompatible"));
                operation.getResponses().addApiResponse("429", error("Cuota local o concurrencia excedida")
                        .addHeaderObject("Retry-After", new io.swagger.v3.oas.models.headers.Header().schema(new StringSchema().example("60"))));
                if (operation.getRequestBody() != null) operation.getResponses().addApiResponse("413", error("Cuerpo demasiado grande"));
                operation.getResponses().values().stream().filter(response -> response.get$ref() == null).forEach(response ->
                        response.addHeaderObject("X-Request-ID", new io.swagger.v3.oas.models.headers.Header().schema(new StringSchema().format("uuid"))));
            }));
            api.getPaths().values().forEach(item -> item.readOperations().forEach(operation ->
                    operation.getResponses().values().stream().filter(response -> response.get$ref() == null).forEach(response ->
                            response.addHeaderObject("Cache-Control", new io.swagger.v3.oas.models.headers.Header()
                                    .description("No almacenar respuestas con datos sensibles")
                                    .schema(new StringSchema()._enum(java.util.List.of("no-store")))))));
            api.getComponents().getResponses().values().forEach(response -> response.addHeaderObject("Cache-Control",
                    new io.swagger.v3.oas.models.headers.Header().schema(new StringSchema()._enum(java.util.List.of("no-store")))));
        };
    }
}
