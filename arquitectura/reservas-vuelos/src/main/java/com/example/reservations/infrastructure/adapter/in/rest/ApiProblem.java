package com.example.reservations.infrastructure.adapter.in.rest;
import io.swagger.v3.oas.annotations.media.Schema;
import java.net.URI;
import java.util.List;
/** Esquema de documentación de ProblemDetail y sus extensiones; el runtime usa ProblemDetail. */
@Schema(name = "ErrorResponse", requiredProperties = {"type", "title", "status", "detail", "instance", "codigo"})
public record ApiProblem(URI type, String title, @Schema(minimum = "400", maximum = "599") int status,
                         String detail, URI instance, String codigo, List<DetalleError> detalles) {
    @Schema(name = "DetalleError", requiredProperties = {"campo", "mensaje"})
    public record DetalleError(String campo, String mensaje) {}
}
