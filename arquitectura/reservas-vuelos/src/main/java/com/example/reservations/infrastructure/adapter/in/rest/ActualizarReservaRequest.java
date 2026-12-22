package com.example.reservations.infrastructure.adapter.in.rest;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import org.hibernate.validator.constraints.UniqueElements;
import java.util.List;
@Schema(name = "ActualizarReservaRequest", additionalProperties = Schema.AdditionalPropertiesValue.FALSE)
public record ActualizarReservaRequest(
        @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String itinerarioId,
        @io.swagger.v3.oas.annotations.media.ArraySchema(minItems = 1, uniqueItems = true,
                schema = @Schema(type = "string", minLength = 1, maxLength = 128, pattern = "^[A-Za-z0-9_-]+$"))
        @NotEmpty @Size(max = 9) @UniqueElements List<@NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String> pasajeroIds) {}
