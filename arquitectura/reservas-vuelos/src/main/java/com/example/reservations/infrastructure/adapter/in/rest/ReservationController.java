package com.example.reservations.infrastructure.adapter.in.rest;
import com.example.reservations.application.port.in.*;
import com.example.reservations.domain.model.Reserva;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.*;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.net.URI;

@RestController
@RequestMapping(value = "/api/v1/reservas", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Reservas", description = "Creación, consulta, modificación y cancelación de reservas")
public class ReservationController {
    private final ReservationUseCases reservations;
    private final ListReservationsUseCase listing;
    private final ReservationHttpMapper mapper;
    private final ReservationEtags etags;
    public ReservationController(ReservationUseCases reservations, ListReservationsUseCase listing,
                                 ReservationHttpMapper mapper, ReservationEtags etags) {
        this.reservations = reservations; this.listing = listing; this.mapper = mapper; this.etags = etags;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "crearReserva", summary = "Crear una reserva",
            description = "Referencias existentes autorizadas. usuarioId debe coincidir con la identidad JWT vinculada. Idempotency-Key es única por usuario: repetir la misma solicitud con la misma clave devuelve la misma reserva, sin crear otra ni emitir otro evento; usarla con una solicitud distinta devuelve 409. No se crean maestros. Valida aeropuertos y fechas futuras. Notificación asíncrona.")
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Reserva creada",
                headers = {@Header(name = "Location", schema = @Schema(type = "string"), description = "URI de la reserva"),
                           @Header(name = "ETag", schema = @Schema(type = "string"), description = "Copiar a If-Match para modificar")},
                content = @Content(schema = @Schema(implementation = ReservaResponse.class))),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/SolicitudInvalida"),
        @ApiResponse(responseCode = "404", ref = "#/components/responses/NoEncontrado"),
        @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflicto"),
        @ApiResponse(responseCode = "default", ref = "#/components/responses/ErrorServicio")})
    public ResponseEntity<ReservaResponse> create(
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) @Pattern(regexp = "^[A-Za-z0-9._:-]+$")
            @Parameter(description = "Clave única por usuario y operación, generada por el cliente.", required = true) String key,
            @Valid @RequestBody CrearReservaRequest request) {
        ReservaResponse response = mapper.toResponse(reservations.create(mapper.toCommand(request), key));
        return ResponseEntity.created(URI.create("/api/v1/reservas/" + response.id()))
                .eTag(etags.of(response)).cacheControl(CacheControl.noStore()).body(response);
    }

    @GetMapping("/{reservaId}")
    @Operation(operationId = "obtenerReserva", summary = "Obtener una reserva",
            description = "Incluye canceladas. Siempre lee el origen. If-None-Match coincidente devuelve 304 sin cuerpo. Cache-Control: no-store; el ETag no autoriza almacenar datos sensibles.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Reserva vigente",
                headers = @Header(name = "ETag", schema = @Schema(type = "string")),
                content = @Content(schema = @Schema(implementation = ReservaResponse.class))),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/SolicitudInvalida"),
        @ApiResponse(responseCode = "404", ref = "#/components/responses/NoEncontrado"),
        @ApiResponse(responseCode = "default", ref = "#/components/responses/ErrorServicio")})
    @ApiResponse(responseCode = "304", description = "Representación sin cambios; sin cuerpo y no-store",
            headers = @Header(name = "ETag", schema = @Schema(type = "string")), content = @Content)
    public ResponseEntity<ReservaResponse> get(
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String reservaId,
            @RequestHeader(value = "If-None-Match", required = false) @Size(max = 4096) String ifNoneMatch) {
        var response = mapper.toResponse(reservations.find(mapper.id(reservaId)));
        return conditional(response, etags.of(response), ifNoneMatch);
    }

    @GetMapping
    @Operation(operationId = "listarReservas", summary = "Listar reservas con cursor",
            description = "Filtros AND; incluye canceladas si no se filtra estado. Orden estable de alta ascendente. Cursores ligados a filtros y límite, sin instantánea entre páginas. Cursor inválido/incompatible: 400. Sin coincidencias: 200 con items vacío.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Página de reservas",
                content = @Content(schema = @Schema(implementation = PaginaReservasResponse.class))),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/SolicitudInvalida"),
        @ApiResponse(responseCode = "default", ref = "#/components/responses/ErrorServicio")})
    @ApiResponse(responseCode = "304", description = "Página sin cambios; sin cuerpo y no-store",
            headers = @Header(name = "ETag", schema = @Schema(type = "string")), content = @Content)
    public ResponseEntity<PaginaReservasResponse> list(
            @RequestParam(required = false) @Size(min = 1, max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String usuarioId,
            @RequestParam(required = false) EstadoReserva estado,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limite,
            @RequestParam(required = false) @Size(min = 1, max = 2048) String cursor,
            @RequestHeader(value = "If-None-Match", required = false) @Size(max = 4096) String ifNoneMatch) {
        var response = mapper.toResponse(listing.list(new ReservationQuery(usuarioId == null ? null : mapper.id(usuarioId),
                estado == null ? null : Reserva.Estado.valueOf(estado.name()), limite, cursor)));
        return conditional(response, etags.of(response), ifNoneMatch);
    }

    @PutMapping(value = "/{reservaId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(operationId = "actualizarReserva", summary = "Reemplazar los datos editables",
            description = "Reemplaza itinerario y pasajeros; propietario inmutable. If-Match debe ser el ETag fuerte completo de la lectura previa. No se aceptan listas, comodín ni tags débiles. Falta/formato inválido: 400; desactualizado: 409 por decisión contractual. Una cancelada no admite cambios. Sin cambios devuelve misma revisión; no genera evento adicional.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Reserva actualizada",
                headers = @Header(name = "ETag", schema = @Schema(type = "string")),
                content = @Content(schema = @Schema(implementation = ReservaResponse.class))),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/SolicitudInvalida"),
        @ApiResponse(responseCode = "404", ref = "#/components/responses/NoEncontrado"),
        @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflicto"),
        @ApiResponse(responseCode = "default", ref = "#/components/responses/ErrorServicio")})
    public ResponseEntity<ReservaResponse> modify(
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String reservaId,
            @RequestHeader("If-Match") @Size(max = 128) @Pattern(regexp = ReservationEtags.PATTERN) String ifMatch,
            @Valid @RequestBody ActualizarReservaRequest request) {
        long id = mapper.id(reservaId);
        // Convertir y validar también los IDs antes de invocar un puerto.
        Datos validated = new Datos(mapper.id(request.itinerarioId()),
                request.pasajeroIds().stream().map(mapper::id).collect(java.util.stream.Collectors.toSet()));
        Reserva current = reservations.find(id);
        etags.requireMatch(ifMatch, mapper.toResponse(current));
        return ok(reservations.modify(id, current.version(),
                new com.example.reservations.domain.model.DatosReserva(current.usuario().id(), validated.itinerary(), validated.passengers())));
    }

    @DeleteMapping("/{reservaId}")
    @Operation(operationId = "cancelarReserva", summary = "Cancelar una reserva",
            description = "Cancelación lógica, sin cuerpo. Exige If-Match fuerte vigente; ausencia/formato inválido: 400; desactualizado: 409. Repetir con ETag vigente devuelve 200 sin nuevo evento. Conserva el recurso para GET.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Reserva cancelada",
                headers = @Header(name = "ETag", schema = @Schema(type = "string")),
                content = @Content(schema = @Schema(implementation = ReservaResponse.class))),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/SolicitudInvalida"),
        @ApiResponse(responseCode = "404", ref = "#/components/responses/NoEncontrado"),
        @ApiResponse(responseCode = "409", ref = "#/components/responses/Conflicto"),
        @ApiResponse(responseCode = "default", ref = "#/components/responses/ErrorServicio")})
    public ResponseEntity<ReservaResponse> cancel(
            @PathVariable @NotBlank @Size(max = 128) @Pattern(regexp = "^[A-Za-z0-9_-]+$") String reservaId,
            @RequestHeader("If-Match") @Size(max = 128) @Pattern(regexp = ReservationEtags.PATTERN) String ifMatch) {
        Reserva current = reservations.find(mapper.id(reservaId));
        etags.requireMatch(ifMatch, mapper.toResponse(current));
        return ok(reservations.cancel(current.id(), current.version()));
    }

    private ResponseEntity<ReservaResponse> ok(Reserva reserva) {
        ReservaResponse response = mapper.toResponse(reserva);
        return ResponseEntity.ok().eTag(etags.of(response)).cacheControl(CacheControl.noStore()).body(response);
    }
    private <T> ResponseEntity<T> conditional(T body, String tag, String ifNoneMatch) {
        boolean unchanged = etags.notModified(ifNoneMatch, tag);
        var response = ResponseEntity.status(unchanged ? 304 : 200)
                .eTag(tag).cacheControl(CacheControl.noStore());
        return unchanged ? response.build() : response.body(body);
    }
    private record Datos(long itinerary, java.util.Set<Long> passengers) {}
}
