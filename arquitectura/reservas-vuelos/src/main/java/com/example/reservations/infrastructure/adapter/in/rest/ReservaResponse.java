package com.example.reservations.infrastructure.adapter.in.rest;
import io.swagger.v3.oas.annotations.media.*;
import java.time.*;
import java.util.List;
@Schema(name = "ReservaResponse", requiredProperties = {"id", "estado", "revision", "usuario", "itinerario", "pasajeros"})
public record ReservaResponse(
        @Schema(example = "100", minLength = 1, maxLength = 128, pattern = "^[A-Za-z0-9_-]+$") String id,
        EstadoReserva estado,
        @Schema(description = "Revisión informativa; para modificar copiar el header ETag a If-Match.", example = "0") String revision,
        UsuarioResponse usuario, ItinerarioResponse itinerario,
        @ArraySchema(minItems = 1) List<PasajeroResponse> pasajeros) {

    @Schema(name = "UsuarioResponse", requiredProperties = {"id"})
    public record UsuarioResponse(@Schema(example = "10") String id) {}

    @Schema(name = "PasajeroResponse", requiredProperties = {"id", "nombre", "apellido", "fechaNacimiento"})
    public record PasajeroResponse(String id,
            @Schema(minLength = 1, maxLength = 100, example = "Ana") String nombre,
            @Schema(minLength = 1, maxLength = 100, example = "Pérez") String apellido,
            @Schema(type = "string", format = "date", example = "1990-01-01") LocalDate fechaNacimiento) {}

    @Schema(name = "ItinerarioResponse", requiredProperties = {"id", "precio", "segmentos"})
    public record ItinerarioResponse(String id, PrecioResponse precio,
            @ArraySchema(minItems = 1, arraySchema = @Schema(description = "Orden ascendente; id y orden únicos dentro del itinerario."))
            List<SegmentoResponse> segmentos) {}

    @Schema(name = "PrecioResponse", requiredProperties = {"importe", "moneda"},
            description = "Precio del itinerario, no implica un cobro ni multiplicación por pasajeros.")
    public record PrecioResponse(
            @Schema(pattern = "^(0|[1-9][0-9]{0,9})\\.[0-9]{2}$", example = "150.00") String importe,
            @Schema(pattern = "^[A-Z]{3}$", example = "PEN") String moneda) {}

    @Schema(name = "SegmentoResponse", requiredProperties = {"id", "orden", "origen", "destino", "aerolinea", "fechaVuelo"})
    public record SegmentoResponse(String id, @Schema(minimum = "1") int orden,
            @Schema(minLength = 1, maxLength = 10, example = "LIM") String origen,
            @Schema(minLength = 1, maxLength = 10, example = "CUZ") String destino,
            @Schema(minLength = 1, maxLength = 100, example = "LATAM") String aerolinea,
            @Schema(type = "string", format = "date-time", example = "2030-12-01T15:00:00Z") Instant fechaVuelo) {}
}
