package com.example.reservations.infrastructure.adapter.in.rest;
import io.swagger.v3.oas.annotations.media.*;
import java.util.List;
@Schema(name = "PaginaReservasResponse", requiredProperties = {"items", "siguienteCursor"})
public record PaginaReservasResponse(
        @ArraySchema(maxItems = 100) List<ReservaResponse> items,
        @Schema(nullable = true, minLength = 1, maxLength = 2048, description = "Cursor opaco; null al terminar.") String siguienteCursor) {}
