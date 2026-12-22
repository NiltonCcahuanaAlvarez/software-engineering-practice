package com.example.reservations.infrastructure.security;
import com.example.reservations.infrastructure.logging.Correlation;
import com.example.reservations.infrastructure.resilience.RequestBudget;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import java.io.*;
import java.time.Clock;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Límites locales por identidad/IP, correlación de la petición y su registro de acceso. Abre el {@code correlationId} y la
 * referencia del actor en el MDC (docs/19-observabilidad.md §1.4) y escribe UNA línea por petición, en el filtro externo:
 * las escrituras, los errores (≥ 400) y las lentas (> 1 s) a INFO; las lecturas rápidas a DEBUG, porque ya las cuenta
 * {@code http.server.requests} (§3.2). Sin bodies, tokens, query strings ni IP.
 */
public final class RequestSafetyFilter extends OncePerRequestFilter {
    private final SecuritySettings settings;
    private final SecurityProblems problems;
    private final Clock clock;
    private final Semaphore concurrent;
    private final boolean ingress;
    private final ActorRefs actors;
    private final MeterRegistry meters;
    private final Map<String, Integer> counts = new HashMap<>();
    private long minute = -1;
    /** Tiempo TOTAL para recibir el cuerpo (auditoría H13). Un cliente que gotea un byte por segundo no pasa de aquí. */
    static final Duration BODY_READ_LIMIT = Duration.ofSeconds(5);
    /** Una petición más lenta que esto se registra a INFO aunque sea una lectura correcta. */
    static final Duration SLOW_REQUEST = Duration.ofSeconds(1);
    private static final Pattern RESERVATION = Pattern.compile("/api/v1/reservas/([1-9][0-9]{0,18})");
    private static final org.slf4j.Logger ACCESS = org.slf4j.LoggerFactory.getLogger("http.access");
    private final Duration bodyReadLimit;
    /** Auditoría O-16: una lectura rechazada (401/403/404/429…) escribe como mucho una línea por actor, ruta y estado cada 10 s. */
    private final com.example.reservations.infrastructure.resilience.ThrottledLog rejectedReads =
            new com.example.reservations.infrastructure.resilience.ThrottledLog(ACCESS, Duration.ofSeconds(10));
    private final com.example.reservations.infrastructure.resilience.ThrottledLog selfLog =
            new com.example.reservations.infrastructure.resilience.ThrottledLog(org.slf4j.LoggerFactory.getLogger("http.access"), Duration.ofMinutes(1));
    public RequestSafetyFilter(SecuritySettings settings, SecurityProblems problems, Clock clock) {
        this(settings, problems, clock, false);
    }
    public RequestSafetyFilter(SecuritySettings settings, SecurityProblems problems, Clock clock, boolean ingress) {
        this(settings, problems, clock, ingress, BODY_READ_LIMIT);
    }
    RequestSafetyFilter(SecuritySettings settings, SecurityProblems problems, Clock clock, boolean ingress, Duration bodyReadLimit) {
        this(settings, problems, clock, ingress, bodyReadLimit, ActorRefs.ephemeral(), new SimpleMeterRegistry());
    }
    public RequestSafetyFilter(SecuritySettings settings, SecurityProblems problems, Clock clock, boolean ingress, ActorRefs actors, MeterRegistry meters) {
        this(settings, problems, clock, ingress, BODY_READ_LIMIT, actors, meters);
    }
    RequestSafetyFilter(SecuritySettings settings, SecurityProblems problems, Clock clock, boolean ingress, Duration bodyReadLimit,
                        ActorRefs actors, MeterRegistry meters) {
        this.bodyReadLimit = bodyReadLimit;
        this.ingress = ingress;
        this.actors = actors;
        this.meters = meters;
        this.settings = settings; this.problems = problems; this.clock = clock; concurrent = new Semaphore(settings.maxConcurrent());
    }
    private static final Pattern CANONICAL_UUID = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    /** El id que el cliente pidió usar, si es válido: {@code X-Request-ID} primero, {@code X-Correlation-Id} como alias. */
    static Optional<String> requestedCorrelation(HttpServletRequest request) {
        for (String header : List.of("X-Request-ID", "X-Correlation-Id")) {
            String value = request.getHeader(header);
            if (value != null && CANONICAL_UUID.matcher(value).matches()) return Optional.of(value.toLowerCase(Locale.ROOT));
        }
        return Optional.empty();
    }
    @Override protected String getAlreadyFilteredAttributeName() { return getClass().getName() + "." + ingress; }
    private synchronized boolean allowed(String key) {
        long current = clock.millis() / 60000;
        if (current != minute) { counts.clear(); minute = current; }
        if (!counts.containsKey(key) && counts.size() >= 10000) return false;
        int count = counts.merge(key, 1, (old, one) -> Math.min(old + 1, settings.requestsPerMinute() + 1));
        return count <= settings.requestsPerMinute();
    }
    /** Clave completa (HMAC) del actor: sirve para el límite; en los logs sólo se escriben sus primeros 12 caracteres. */
    private String identity(HttpServletRequest request) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        String source = !ingress && auth != null && auth.getPrincipal() instanceof Jwt jwt
                ? jwt.getIssuer() + "|" + jwt.getSubject() : "anonymous|" + request.getRemoteAddr();
        return actors.key(source);
    }
    /** Lee hasta maxBodyBytes+1 bytes; devuelve null si se agota el tiempo total (no se vuelve a leer del cliente). */
    private byte[] readBody(InputStream input) throws IOException {
        long deadline = System.nanoTime() + bodyReadLimit.toNanos();
        var out = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int limit = settings.maxBodyBytes() + 1;
        while (out.size() < limit) {
            int read = input.read(chunk, 0, Math.min(chunk.length, limit - out.size()));
            if (read < 0) break;
            out.write(chunk, 0, read);
            if (System.nanoTime() - deadline > 0) return null;
        }
        return out.toByteArray();
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        long started = System.nanoTime();
        // Etapa 21: un cliente puede traer su propio id (X-Request-ID o X-Correlation-Id) para seguir su petición de punta a punta, pero SÓLO si
        // es un UUID canónico: así no puede inyectar texto en el log, ni escribir un id más largo que el campo del evento, y el tipo
        // (UUID) que viaja en el outbox no cambia. Cualquier otro valor se ignora y se genera uno.
        String correlation = request.getAttribute("security.requestId") instanceof String existing ? existing
                : requestedCorrelation(request).orElseGet(() -> UUID.randomUUID().toString());
        request.setAttribute("security.requestId", correlation); response.setHeader("X-Request-ID", correlation);
        String actorKey = identity(request);
        String actor = ActorRefs.ref(actorKey);
        // El filtro externo es el dueño de la correlación; el interno la hereda (openIfAbsent) y sólo cambia el actor.
        try (var correlationScope = Correlation.openIfAbsent(correlation); var actorScope = Correlation.actor(actor)) {
            if (!ingress) request.setAttribute("security.actorRef", actor);
            boolean acquired = false;
            try {
                if (!allowed(actorKey)) { problems.write(request, response, 429, "rate_limit"); return; }
                if (request.getContentLengthLong() > settings.maxBodyBytes()) { problems.write(request, response, 413); return; }
                HttpServletRequest forwarded = request;
                if (Set.of("POST", "PUT", "PATCH").contains(request.getMethod())) {
                    // Auditoría H13: el cuerpo se lee ANTES de tomar un permiso de concurrencia y con un tiempo total máximo. Antes
                    // se leía dentro del permiso: 64 clientes lentos dejaban a todos los demás en 429. Ahora un cliente lento sólo
                    // ocupa un hilo del conector (acotado por el timeout del conector y por este límite), no una plaza de trabajo.
                    byte[] body;
                    try { body = readBody(request.getInputStream()); }
                    catch (IOException slow) {
                        // Tomcat entrega el vencimiento de su timeout de lectura como ClientAbortException (una IOException) y, con la
                        // petición ya marcada como errónea, sustituye la respuesta al despachar a /error: medido con un cliente
                        // real que no envía nada, lo que llega es 401 (/error exige identidad), no este 408, y la conexión se
                        // cierra. Lo que importa aquí es que el hilo se libera sin haber tomado un permiso; el 408 sí llega
                        // intacto cuando es este filtro quien corta (límite total, rama de abajo).
                        problems.write(request, response, 408); return; }
                    if (body == null) { problems.write(request, response, 408); return; }
                    if (body.length > settings.maxBodyBytes()) { problems.write(request, response, 413); return; }
                    forwarded = new BufferedRequest(request, body);
                }
                if (!(acquired = concurrent.tryAcquire())) { problems.write(request, response, 429, "concurrency_limit"); return; }
                chain.doFilter(forwarded, response);
            } finally {
                if (acquired) concurrent.release();
                // La observabilidad nunca rompe una petición (medido: un SLO inválido en una métrica hizo fallar todos los POST).
                if (ingress) {
                    try { logAccess(request, response, started, actor); }
                    catch (RuntimeException failure) {
                        selfLog.log(org.slf4j.event.Level.WARN, "access-log", "task.failed", "Falló el registro de acceso",
                                "task", "access-log", "errorClass", failure.getClass().getSimpleName());
                    }
                }
            }
        }
    }
    /** Una línea por petición (docs/19 §1.3, §3.2). El actor autenticado lo deja el filtro interno en un atributo. */
    private void logAccess(HttpServletRequest request, HttpServletResponse response, long started, String ingressActor) {
        long nanos = System.nanoTime() - started;
        String method = Set.of("GET","HEAD","POST","PUT","DELETE","PATCH","OPTIONS").contains(request.getMethod()) ? request.getMethod() : "OTHER";
        String path = request.getRequestURI();
        var matcher = RESERVATION.matcher(path);
        String route = matcher.matches() ? "/api/v1/reservas/{id}" : path.equals("/api/v1/reservas") ? path : path.startsWith("/actuator") ? "/actuator/**" : "other";
        int status = response.getStatus();
        boolean write = !method.equals("GET") && !method.equals("HEAD") && !method.equals("OPTIONS");
        boolean important = write || status >= 400 || nanos > SLOW_REQUEST.toNanos();
        var snapshot = RequestBudget.snapshot();
        snapshot.ifPresent(s -> recordStages(method, s));
        String errorCode = com.example.reservations.infrastructure.observability.ErrorCodes.of(request);
        String outcome = status >= 500 ? "server_error" : status >= 400 ? "client_error" : status >= 300 ? "redirect" : "success";
        boolean rejectedRead = !write && status >= 400 && status < 500 && nanos <= SLOW_REQUEST.toNanos();
        var builder = important ? ACCESS.atInfo() : ACCESS.atDebug();
        builder = builder.addKeyValue("event", "http.request").addKeyValue("http.request.method", method).addKeyValue("route", route)
                .addKeyValue("http.response.status_code", status).addKeyValue("outcome", outcome).addKeyValue("duration_ms", nanos / 1_000_000)
                .addKeyValue("operation", com.example.reservations.infrastructure.observability.Operations.of(method, route));
        if (errorCode != null) builder = builder.addKeyValue("error.code", errorCode);
        if (matcher.matches()) builder = builder.addKeyValue("reservationId", matcher.group(1));
        if (snapshot.isPresent()) {
            var s = snapshot.get();
            builder = builder.addKeyValue("catalog_calls", s.catalogCalls()).addKeyValue("catalog_ms", s.catalogNanos() / 1_000_000)
                    .addKeyValue("degraded", s.degraded());
        }
        // actorRef y correlationId van SIEMPRE por el MDC, nunca como par clave-valor: si un registro trae el mismo nombre en
        // ambos, el formateador ECS lanza "Duplicate nested pairs" y el registro entero se pierde (medido).
        // El MDC del filtro externo tiene el actor anónimo; aquí se deja el del autenticado, que fijó el filtro interno.
        String actorRef = request.getAttribute("security.actorRef") instanceof String ref ? ref : ingressActor;
        try (var actor = Correlation.actor(actorRef)) {
            if (rejectedRead) {
                // El contador (http.server.requests, reservations.errors) sigue contando todas; el log deja una por clave y cuántas se omitieron.
                var keyValues = new java.util.ArrayList<Object>(java.util.List.of("http.request.method", method, "route", route,
                        "http.response.status_code", status, "outcome", outcome, "duration_ms", nanos / 1_000_000,
                        "operation", com.example.reservations.infrastructure.observability.Operations.of(method, route)));
                if (errorCode != null) { keyValues.add("error.code"); keyValues.add(errorCode); }
                if (matcher.matches()) { keyValues.add("reservationId"); keyValues.add(matcher.group(1)); }
                rejectedReads.log(org.slf4j.event.Level.INFO, actorRef + ":" + route + ":" + status, "http.request", "Petición atendida", keyValues.toArray());
            } else {
                builder.log("Petición atendida");
            }
        }
    }
    /** Tiempo acumulado por tramo (docs/19 §4.3). Sólo se registra lo que la petición usó, y las escrituras cuentan sus llamadas al catálogo. */
    private void recordStages(String method, RequestBudget.Snapshot s) {
        for (RequestBudget.Stage stage : RequestBudget.Stage.values()) {
            long nanos = s.nanos(stage);
            if (nanos <= 0) continue;
            Timer.builder("reservations.request.stage").tag("stage", stage.name().toLowerCase(Locale.ROOT))
                    .serviceLevelObjectives(Duration.ofMillis(50), Duration.ofMillis(100), Duration.ofMillis(250), Duration.ofMillis(500),
                            Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(3), Duration.ofSeconds(4), Duration.ofSeconds(5))
                    .register(meters).record(Duration.ofNanos(nanos));
        }
        // Una vez por RESPUESTA y fuente (reservations.catalog.fallback cuenta consultas: una sola reserva con 5 ciudades viejas sumaba 5).
        for (String source : s.degraded()) meters.counter("reservations.responses.degraded", "source", source).increment();
        if (method.equals("POST") || method.equals("PUT")) {
            DistributionSummary.builder("reservations.request.catalog_calls").serviceLevelObjectives(1, 2, 4, 8, 16, 24)
                    .register(meters).record(s.catalogCalls());
        }
    }
    private static final class BufferedRequest extends HttpServletRequestWrapper {
        private final byte[] bytes;
        BufferedRequest(HttpServletRequest request, byte[] bytes) { super(request); this.bytes = bytes; }
        @Override public ServletInputStream getInputStream() {
            var input = new ByteArrayInputStream(bytes);
            return new ServletInputStream() {
                @Override public int read() { return input.read(); }
                @Override public boolean isFinished() { return input.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException("Sólo MVC síncrono"); }
            };
        }
        @Override public BufferedReader getReader() { return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8)); }
    }
}
