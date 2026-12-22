package com.example.reservations.infrastructure.security;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.example.reservations.infrastructure.logging.Correlation;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;

/** docs/19-observabilidad.md §1.3 y §3.2: una línea de acceso por petición, con la correlación en el MDC y sin datos sensibles. */
class RequestSafetyFilterAccessLogTest {
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final SecurityProblems problems = new SecurityProblems(new ObjectMapper(), meters);
    private final ActorRefs actors = ActorRefs.withKey("clave-de-prueba");
    private final ch.qos.logback.classic.Logger access = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger("http.access");
    private final ch.qos.logback.classic.Logger audit = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger("security.audit");
    private final ListAppender<ILoggingEvent> lines = new ListAppender<>();
    private final ListAppender<ILoggingEvent> rejections = new ListAppender<>();
    private ch.qos.logback.classic.Level previousLevel;

    @BeforeEach void attach() {
        lines.start(); rejections.start(); access.addAppender(lines); audit.addAppender(rejections);
        previousLevel = access.getLevel(); access.setLevel(ch.qos.logback.classic.Level.DEBUG);
    }
    @AfterEach void detach() { access.detachAppender(lines); audit.detachAppender(rejections); access.setLevel(previousLevel); MDC.clear(); }

    private RequestSafetyFilter ingress(int perMinute) {
        return new RequestSafetyFilter(new SecuritySettings("", "", "", perMinute, 4, 1000), problems, Clock.systemUTC(), true, actors, meters);
    }
    private static Map<String, Object> fields(ILoggingEvent event) {
        var result = new java.util.LinkedHashMap<String, Object>();
        event.getKeyValuePairs().forEach(kv -> result.put(kv.key, kv.value));
        return result;
    }

    @Test void aWriteIsLoggedOnceAtInfoWithTheCorrelationInTheMdcAndNoPath() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/v1/reservas/42");
        request.setRemoteAddr("203.0.113.9"); request.setContent("{}".getBytes());
        var response = new MockHttpServletResponse();
        var seenInChain = new AtomicReference<String>();
        ingress(100).doFilter(request, response, (req, res) -> seenInChain.set(MDC.get(Correlation.KEY)));
        assertThat(lines.list).hasSize(1);
        var line = lines.list.getFirst();
        assertThat(line.getLevel()).isEqualTo(ch.qos.logback.classic.Level.INFO);
        assertThat(line.getFormattedMessage()).isEqualTo("Petición atendida");
        var f = fields(line);
        assertThat(f).containsEntry("event", "http.request").containsEntry("http.request.method", "POST").containsEntry("route", "/api/v1/reservas/{id}")
                .containsEntry("reservationId", "42").containsKey("duration_ms").doesNotContainKeys("actorRef", "correlationId");
        assertThat(line.getMDCPropertyMap().get(Correlation.ACTOR)).hasSize(12).doesNotContain("203.0.113.9");
        assertThat(line.getMDCPropertyMap()).containsEntry(Correlation.KEY, response.getHeader("X-Request-ID"));
        assertThat(seenInChain.get()).as("el MDC está abierto mientras corre el resto de la cadena").isEqualTo(response.getHeader("X-Request-ID"));
        assertThat(MDC.get(Correlation.KEY)).as("y se limpia al terminar: no se filtra al siguiente trabajo del hilo").isNull();
        assertThat(f.values().toString()).doesNotContain("/api/v1/reservas/42");
    }

    @Test void aFastSuccessfulReadIsOnlyDebugButAnErrorIsInfo() throws Exception {
        var okResponse = new MockHttpServletResponse();
        ingress(100).doFilter(new MockHttpServletRequest("GET", "/api/v1/reservas/7"), okResponse, (req, res) -> { });
        assertThat(lines.list.getFirst().getLevel()).isEqualTo(ch.qos.logback.classic.Level.DEBUG);
        lines.list.clear();
        ingress(100).doFilter(new MockHttpServletRequest("GET", "/api/v1/reservas/7"), new MockHttpServletResponse(), (req, res) -> ((MockHttpServletResponse) res).setStatus(404));
        assertThat(lines.list.getFirst().getLevel()).isEqualTo(ch.qos.logback.classic.Level.INFO);
        assertThat(fields(lines.list.getFirst())).containsEntry("http.response.status_code", 404);
    }

    @Test void theInnerFilterNeverLogsAndNeverClearsTheOuterCorrelation() throws Exception {
        var inner = new RequestSafetyFilter(new SecuritySettings("", "", "", 100, 4, 1000), problems, Clock.systemUTC(), false, actors, meters);
        var outer = ingress(100);
        var request = new MockHttpServletRequest("GET", "/api/v1/reservas");
        var afterInner = new AtomicReference<String>();
        outer.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
            inner.doFilter(req, res, (r2, s2) -> { });
            afterInner.set(MDC.get(Correlation.KEY));
        });
        assertThat(afterInner.get()).as("el filtro interno hereda la correlación y no la borra").isNotNull();
        assertThat(lines.list).as("una línea por petición, no una por filtro").hasSize(1);
    }

    @Test void aRejectionIsCountedAndLoggedOncePerMinutePerActorWithItsReason() throws Exception {
        var filter = ingress(1);
        for (int i = 0; i < 4; i++) {
            var response = new MockHttpServletResponse();
            var request = new MockHttpServletRequest("GET", "/api/v1/reservas");
            request.setRemoteAddr("198.51.100.4");
            filter.doFilter(request, response, (req, res) -> { });
        }
        // 1 pasa, 3 reciben 429: se cuentan las tres, pero el aviso del mismo actor y estado sale una sola vez.
        assertThat(meters.get("reservations.security.rejected").tag("status", "429").counter().count()).isEqualTo(3);
        assertThat(rejections.list).hasSize(1);
        assertThat(fields(rejections.list.getFirst())).containsEntry("event", "security.rejected").containsEntry("status", 429).containsEntry("reason", "rate_limit");
        assertThat(rejections.list.getFirst().getMDCPropertyMap()).containsKey(Correlation.KEY);
    }

    @Test void theActorReferenceIsAKeyedHashSoItCannotBeReversedWithADictionary() {
        String subject = "https://issuer.example|1234";
        String withKey = ActorRefs.withKey("clave-A").key(subject);
        assertThat(withKey).isEqualTo(ActorRefs.withKey("clave-A").key(subject)).isNotEqualTo(ActorRefs.withKey("clave-B").key(subject));
        assertThat(withKey).isNotEqualTo(java.util.HexFormat.of().formatHex(sha256(subject)));
        assertThat(ActorRefs.ephemeral().key(subject)).as("sin clave configurada cambia por proceso").isNotEqualTo(withKey);
        assertThat(ActorRefs.withKey("").stable()).isFalse();
        assertThat(ActorRefs.withKey("clave-A").stable()).isTrue();
    }
    private static byte[] sha256(String text) {
        try { return java.security.MessageDigest.getInstance("SHA-256").digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    /** Etapa 21: un cliente puede traer su propio id para seguir su petición, pero sólo si es un UUID canónico. */
    @Test void aClientCanBringItsOwnRequestIdOnlyIfItIsACanonicalUuid() throws Exception {
        String known = "0b8e1c7a-5d3f-4a8e-9b21-7c6d5e4f3a21";
        for (String header : new String[]{"X-Request-ID", "X-Correlation-Id"}) {
            var request = new MockHttpServletRequest("POST", "/api/v1/reservas"); request.setContent("{}".getBytes());
            request.addHeader(header, known.toUpperCase());
            var response = new MockHttpServletResponse();
            var seen = new AtomicReference<String>();
            ingress(100).doFilter(request, response, (req, res) -> seen.set(MDC.get(Correlation.KEY)));
            assertThat(response.getHeader("X-Request-ID")).as(header).isEqualTo(known);
            assertThat(seen.get()).as("el MDC lleva el id del cliente, normalizado").isEqualTo(known);
            assertThat(lines.list.getLast().getMDCPropertyMap()).containsEntry(Correlation.KEY, known);
        }
        lines.list.clear();
        for (String hostile : new String[]{"no-es-un-uuid", "0b8e1c7a-5d3f-4a8e-9b21-7c6d5e4f3a2", "0b8e1c7a-5d3f-4a8e-9b21-7c6d5e4f3a21-extra", "x".repeat(5000),
                "0b8e1c7a-5d3f-4a8e-9b21-7c6d5e4f3a2z", " 0b8e1c7a-5d3f-4a8e-9b21-7c6d5e4f3a21", "{\"event\":\"falso\"}", "0b8e1c7a-5d3f-4a8e-9b21-7c6d5e4f3a21\r\nX-Falso: 1"}) {
            var request = new MockHttpServletRequest("GET", "/api/v1/reservas");
            request.addHeader("X-Request-ID", hostile);
            var response = new MockHttpServletResponse();
            ingress(100).doFilter(request, response, (req, res) -> { });
            String used = response.getHeader("X-Request-ID");
            assertThat(used).as("valor hostil: %.30s", hostile).isNotEqualTo(hostile).matches("[0-9a-f-]{36}");
            assertThat(java.util.UUID.fromString(used)).isNotNull();
        }
        assertThat(lines.list).as("ningún valor hostil llegó a un registro").allSatisfy(e -> assertThat(e.getMDCPropertyMap().get(Correlation.KEY)).matches("[0-9a-f-]{36}"));
    }

    @Test void theAccessLineNamesTheBusinessOperation() throws Exception {
        var request = new MockHttpServletRequest("PUT", "/api/v1/reservas/42"); request.setContent("{}".getBytes());
        ingress(100).doFilter(request, new MockHttpServletResponse(), (req, res) -> { });
        assertThat(fields(lines.list.getLast())).containsEntry("operation", "modify");
    }
}
