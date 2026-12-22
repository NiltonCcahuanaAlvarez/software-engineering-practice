package com.example.reservations.infrastructure.adapter.in.rest;
import com.example.reservations.domain.exception.*;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.*;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.transaction.TransactionException;
import java.net.URI;
import java.util.List;
@RestControllerAdvice
public class ReservationExceptionHandler extends ResponseEntityExceptionHandler {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ReservationExceptionHandler.class);
    private final MeterRegistry metrics;
    /** Un fallo de dependencia no escribe una línea por petición (auditoría O-10): una por minuto y causa, con cuántas se suprimieron. */
    private final com.example.reservations.infrastructure.resilience.ThrottledLog throttled = new com.example.reservations.infrastructure.resilience.ThrottledLog(log, java.time.Duration.ofMinutes(1));
    public ReservationExceptionHandler(ObjectProvider<MeterRegistry> registries) {
        this.metrics = registries.getIfAvailable(SimpleMeterRegistry::new);
    }
    @ExceptionHandler(com.example.reservations.application.exception.ForbiddenOperationException.class)
    ResponseEntity<Object> forbidden(WebRequest request) {
        return problem(403, "OPERACION_NO_PERMITIDA", "La operación no está permitida.", null, request, new HttpHeaders());
    }
    @ExceptionHandler(com.example.reservations.application.exception.ExternalCatalogException.class)
    ResponseEntity<Object> externalCatalog(com.example.reservations.application.exception.ExternalCatalogException ex, WebRequest request) {
        var kind = ex.kind();
        boolean permanent = kind == com.example.reservations.application.exception.ExternalCatalogException.Kind.CLIENT_ERROR
                || kind == com.example.reservations.application.exception.ExternalCatalogException.Kind.INVALID_RESPONSE;
        metrics.counter("reservations.catalog.unavailable", "kind", kind.name()).increment();
        if (permanent) {
            // Credencial vencida, ruta o contrato incorrectos: reintentar no lo arregla y hay que enterarse (auditoría H1/H6).
            // ERROR y no WARN (auditoría O-13): su alerta es "page" porque hace falta una persona (credencial vencida, ruta o contrato).
            throttled.log(org.slf4j.event.Level.ERROR, "catalog:client_error:" + ex.upstreamStatus(), "dependency.call",
                    "Catálogo de ciudades rechazó la integración", "dependency", "catalog", "outcome", "client_error",
                    "kind", kind.name(), "upstream_status", String.valueOf(ex.upstreamStatus()));
            metrics.counter("reservations.catalog.client_error", "status", String.valueOf(ex.upstreamStatus())).increment();
            return problem(503, "CATALOGO_NO_DISPONIBLE", "No se pudo verificar el catálogo de ciudades.", null, request, new HttpHeaders());
        }
        // Circuito abierto: el cliente puede volver a intentarlo cuando el circuito pase a semiabierto (30 s).
        boolean open = kind == com.example.reservations.application.exception.ExternalCatalogException.Kind.CIRCUIT_OPEN;
        return problem(503, "CATALOGO_NO_DISPONIBLE", "No se pudo verificar el catálogo de ciudades.", null, request, retryAfter(open ? 30 : 5));
    }
    /**
     * Base de datos no disponible o saturada en una LECTURA (la escritura ya se traduce en el adaptador): timeout de
     * sentencia o de transacción, pool agotado, conexión caída. Es 503 con Retry-After, no un defecto (auditoría H2).
     * Sólo se registra el tipo: el mensaje puede incluir SQL o parámetros.
     */
    @ExceptionHandler({TransientDataAccessException.class, DataAccessResourceFailureException.class, TransactionException.class,
            org.hibernate.TransactionException.class})
    ResponseEntity<Object> databaseUnavailable(Exception ex, WebRequest request) {
        Throwable root = ex;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        persistenceUnavailable(ex, root, request instanceof ServletWebRequest servlet && servlet.getHttpMethod() != null
                && (servlet.getHttpMethod() == HttpMethod.GET || servlet.getHttpMethod() == HttpMethod.HEAD) ? "read" : "write");
        return problem(503, "SERVICIO_NO_DISPONIBLE", "No se pudo completar la operación en este momento.", null, request, retryAfter(5));
    }
    /** JpaSystemException y similares: sólo son 503 si la causa real es de disponibilidad; si no, es un defecto (500). */
    @ExceptionHandler(org.springframework.dao.UncategorizedDataAccessException.class)
    ResponseEntity<Object> uncategorizedData(org.springframework.dao.UncategorizedDataAccessException ex, WebRequest request) {
        return com.example.reservations.infrastructure.resilience.DataAccessFailures.isAvailability(ex)
                ? databaseUnavailable(ex, request) : unexpected(ex, request);
    }
    /**
     * Contador y registro (con límite de frecuencia) de una base no disponible o saturada, de lectura o de escritura. La etiqueta es una
     * categoría CERRADA; la clase concreta va al log (auditoría O-15).
     */
    private void persistenceUnavailable(Throwable ex, Throwable root, String operation) {
        var category = com.example.reservations.infrastructure.resilience.ErrorCategory.of(ex);
        metrics.counter("reservations.persistence.unavailable", "operation", operation, "category", category.label()).increment();
        throttled.log(org.slf4j.event.Level.WARN, "database:" + operation + ":" + category, "dependency.call",
                "Base de datos no disponible", "dependency", "database", "outcome", operation.equals("write") ? "write_failed" : "unavailable",
                "category", category.label(), "errorClass", ex.getClass().getSimpleName(), "rootCause", root.getClass().getSimpleName());
    }
    @ExceptionHandler(com.example.reservations.infrastructure.resilience.DeadlineExceededException.class)
    ResponseEntity<Object> deadline(WebRequest request) {
        metrics.counter("reservations.deadline.exceeded").increment();
        throttled.log(org.slf4j.event.Level.WARN, "deadline", "request.deadline", "Plazo de la petición agotado");
        return problem(503, "PLAZO_AGOTADO", "No se pudo completar la operación dentro del tiempo permitido.", null, request, retryAfter(5));
    }
    @ExceptionHandler({IllegalArgumentException.class, UnknownAirportException.class})
    ResponseEntity<Object> invalid(Exception ex, WebRequest request) {
        return problem(400, "SOLICITUD_INVALIDA", "La solicitud contiene datos inválidos.", null, request, new HttpHeaders());
    }
    @ExceptionHandler(ReservationNotFoundException.class)
    ResponseEntity<Object> notFound(ReservationNotFoundException ex, WebRequest request) {
        return problem(404, "RECURSO_NO_ENCONTRADO", "No se encontró la reserva.", null, request, new HttpHeaders());
    }
    @ExceptionHandler(ReferenceNotFoundException.class)
    ResponseEntity<Object> reference(ReferenceNotFoundException ex, WebRequest request) {
        boolean user = "usuario".equals(ex.resourceType());
        return problem(user ? 400 : 404, user ? "USUARIO_INVALIDO" : "RECURSO_NO_ENCONTRADO",
                user ? "El usuario indicado no es válido." : "No se encontró una referencia de la reserva.",
                null, request, new HttpHeaders());
    }
    @ExceptionHandler(VersionConflictException.class)
    ResponseEntity<Object> stale(VersionConflictException ex, WebRequest request) {
        return problem(409, "REVISION_DESACTUALIZADA", "La reserva cambió; consulta su ETag vigente.",
                null, request, new HttpHeaders());
    }
    @ExceptionHandler(DuplicateReservationException.class)
    ResponseEntity<Object> duplicate(DuplicateReservationException ex, WebRequest request) {
        return problem(409, "CLAVE_IDEMPOTENCIA_UTILIZADA", "La clave de idempotencia ya fue utilizada.",
                null, request, new HttpHeaders());
    }
    @ExceptionHandler(ReservationNotModifiableException.class)
    ResponseEntity<Object> cancelled(ReservationNotModifiableException ex, WebRequest request) {
        return problem(409, "RESERVA_CANCELADA", "No se puede modificar una reserva cancelada.",
                null, request, new HttpHeaders());
    }
    /**
     * La escritura falló (el adaptador traduce los fallos de acceso a datos a esta excepción). Antes respondía 503 sin un log ni una
     * métrica (auditoría O-03). Un defecto de serialización ya no llega aquí: el adaptador lo lanza como error interno (500).
     */
    @ExceptionHandler(PersistenceException.class)
    ResponseEntity<Object> unavailable(PersistenceException ex, WebRequest request) {
        Throwable root = ex;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        persistenceUnavailable(ex, root, "write");
        return problem(503, "SERVICIO_NO_DISPONIBLE", "No se pudo completar la operación en este momento.",
                null, request, retryAfter(5));
    }
    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> unexpected(Exception ex, WebRequest request) {
        Throwable root = ex;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        // Nombres completos de clase (nunca mensajes): permiten distinguir p. ej. org.hibernate.TransactionException de la de Spring.
        // ERROR: el sistema no supo qué hacer (un defecto). Se escribe el TIPO, la causa raíz y las primeras líneas de su traza;
        // nunca el mensaje ni el Throwable (puede traer SQL o datos): docs/19 §2 y §3.3.
        log.atError().addKeyValue("event", "error.unexpected").addKeyValue("errorClass", ex.getClass().getName())
                .addKeyValue("rootCause", root.getClass().getName())
                .addKeyValue("frames", com.example.reservations.infrastructure.logging.StackFrames.top(root, 6)).log("Error interno de reserva");
        return problem(500, "ERROR_INTERNO", "No se pudo completar la operación.",
                null, request, new HttpHeaders());
    }
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode status, WebRequest request) {
        List<ApiProblem.DetalleError> details = null;
        if (ex instanceof MethodArgumentNotValidException invalid) {
            details = invalid.getBindingResult().getFieldErrors().stream()
                    .map(e -> new ApiProblem.DetalleError(e.getField(), "Valor inválido")).distinct().limit(20).toList();
        }
        String code = status.value() == 404 ? "RECURSO_NO_ENCONTRADO" : "SOLICITUD_INVALIDA";
        String message = status.value() == 404 ? "No se encontró el recurso." : "La solicitud no es válida para esta operación.";
        if (status.is5xxServerError()) { code = "ERROR_INTERNO"; message = "No se pudo completar la operación."; }
        return problem(status.value(), code, message, details, request, headers);
    }
    private static HttpHeaders retryAfter(int seconds) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, Integer.toString(seconds));
        return headers;
    }
    private ResponseEntity<Object> problem(int status, String code, String detail,
                                            List<ApiProblem.DetalleError> details, WebRequest request, HttpHeaders source) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(status), detail);
        problem.setType(URI.create("urn:reservations:problem:" + code.toLowerCase(java.util.Locale.ROOT).replace('_', '-')));
        problem.setTitle(HttpStatus.valueOf(status).getReasonPhrase());
        if (request instanceof ServletWebRequest servlet) {
            problem.setInstance(URI.create(servlet.getRequest().getRequestURI()));
        }
        problem.setProperty("codigo", code);
        com.example.reservations.infrastructure.observability.ErrorCodes.record(
                request instanceof ServletWebRequest servletRequest ? servletRequest.getRequest() : null, metrics, code);
        if (details != null && !details.isEmpty()) problem.setProperty("detalles", details);
        HttpHeaders headers = new HttpHeaders(source);
        headers.setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        headers.setCacheControl(CacheControl.noStore());
        return new ResponseEntity<>(problem, headers, status);
    }
}
