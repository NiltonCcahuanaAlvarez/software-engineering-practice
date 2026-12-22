package com.example.reservations.infrastructure.logging;

import com.example.reservations.TestJwtConfiguration;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;

/**
 * Etapa 19 (docs/19-observabilidad.md): lo que sólo se puede comprobar contra el contexto completo y la salida real de consola.
 * Formato ECS con campos y MDC de primer nivel, plantilla de ruta en las métricas, UNA línea de acceso por escritura con la
 * misma correlación que el evento de negocio y que el evento del outbox, ausencia de datos sensibles en toda la salida y
 * seguridad del puerto de gestión.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"reservations.airports=LIM,CUZ,AQP", "reservations.security.requests-per-minute=10000", "management.server.port=0",
                "reservations.airport-provider.auth-value=" + ObservabilityIT.API_KEY})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
@org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability
@org.springframework.context.annotation.Import(TestJwtConfiguration.class)
class ObservabilityIT {
    private static final String SCHEMA = "test_obs_" + UUID.randomUUID().toString().replace("-", "");
    /** Valores sembrados que NUNCA pueden aparecer en un log: nombre y apellido de un pasajero. */
    private static final String CANARY_NAME = "CANARIO-NOMBRE-7731", CANARY_SURNAME = "CANARIO-APELLIDO-9942";
    private static PostgreSQLContainer<?> postgres;
    private static String jdbcBase, jdbcUser, jdbcPassword;
    /** Valor de la credencial del catálogo: NO puede aparecer jamás en la salida, ni siquiera con DEBUG del cliente HTTP. */
    static final String API_KEY = "SUPER-SECRET-KEY-0123456789";
    /** Catálogo de ciudades simulado (servidor JDK): contesta que existe cualquier código y recuerda las cabeceras que recibió. */
    private static com.sun.net.httpserver.HttpServer catalog;
    private static final java.util.List<java.util.Map<String, java.util.List<String>>> CATALOG_CALLS = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static void startCatalog() {
        try {
            catalog = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
            catalog.createContext("/cities", exchange -> {
                CATALOG_CALLS.add(new java.util.HashMap<>(exchange.getRequestHeaders()));
                String query = exchange.getRequestURI().getQuery();
                String code = query == null ? "XXX" : query.replace("airportCode=", "");
                byte[] body = ("{\"cities\":[{\"airportCode\":\"" + code + "\",\"name\":\"Ciudad\"}]}").getBytes();
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body); exchange.close();
            });
            catalog.start();
        } catch (java.io.IOException e) { throw new IllegalStateException(e); }
    }
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        startCatalog();
        registry.add("reservations.airport-provider.enabled", () -> "true");
        registry.add("reservations.airport-provider.base-url", () -> "http://127.0.0.1:" + catalog.getAddress().getPort());
        String url = System.getenv("TEST_DATABASE_URL");
        String user = System.getenv().getOrDefault("TEST_DATABASE_USER", "reservations");
        String password = System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "reservations_dev");
        if (url == null || url.isBlank()) {
            postgres = new PostgreSQLContainer<>("postgres:18-alpine").withDatabaseName("reservations_test");
            postgres.start();
            url = postgres.getJdbcUrl(); user = postgres.getUsername(); password = postgres.getPassword();
        }
        jdbcBase = url; jdbcUser = user; jdbcPassword = password;
        final String jdbcUrl = url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA;
        final String username = user, secret = password;
        registry.add("spring.datasource.url", () -> jdbcUrl);
        registry.add("spring.datasource.username", () -> username);
        registry.add("spring.datasource.password", () -> secret);
        registry.add("spring.flyway.schemas", () -> SCHEMA);
        registry.add("spring.flyway.default-schema", () -> SCHEMA);
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
    }
    @Autowired org.springframework.boot.test.web.client.TestRestTemplate http;
    @Autowired MeterRegistry meters;
    @Autowired JdbcTemplate jdbc;
    @Value("${local.management.port}") int managementPort;
    @Value("${local.server.port}") int serverPort;
    private final ObjectMapper json = new ObjectMapper();

    @AfterAll void cleanup() {
        catalog.stop(0);
        jdbc.execute("DROP SCHEMA " + SCHEMA + " CASCADE");
        if (postgres != null) postgres.stop();
    }
    @BeforeEach void seed() {
        jdbc.execute("TRUNCATE outbox_message, notification_work, notification_inbox, notification_cursor, notification_local_effect, messaging_recovery, reservation_security_audit, reservation_outbox, reserva_pasajero, reserva, itinerario_segmento, itinerario, segmento, usuario_pasajero_permiso, identity_binding, pasajero, usuario RESTART IDENTITY CASCADE");
        jdbc.execute("INSERT INTO usuario DEFAULT VALUES");
        jdbc.update("INSERT INTO identity_binding(issuer,subject,usuario_id) VALUES (?, 'user-1',1)", TestJwtConfiguration.ISSUER);
        jdbc.update("INSERT INTO pasajero(nombre,apellido,fecha_nacimiento) VALUES (?,?,'1990-01-01')", CANARY_NAME, CANARY_SURNAME);
        jdbc.execute("INSERT INTO usuario_pasajero_permiso VALUES (1,1)");
        jdbc.execute("INSERT INTO segmento(origen,destino,aerolinea,fecha) VALUES ('LIM','CUZ','LATAM','2099-01-01 10:00')");
        jdbc.execute("INSERT INTO itinerario(precio,moneda) VALUES (100.00,'PEN')");
        jdbc.execute("INSERT INTO itinerario_segmento(itinerario_id,segmento_id,orden) VALUES (1,1,1)");
        jdbc.execute("INSERT INTO itinerario(precio,moneda) VALUES (200.00,'USD')");                                    // itinerario 2: para modificar
        jdbc.execute("INSERT INTO itinerario_segmento(itinerario_id,segmento_id,orden) VALUES (2,1,1)");
        jdbc.execute("INSERT INTO segmento(origen,destino,aerolinea,fecha) VALUES ('TRU','PIU','LATAM','2099-01-01 12:00')");  // ciudades que ninguna otra prueba consulta
        jdbc.execute("INSERT INTO itinerario(precio,moneda) VALUES (50.00,'PEN')");
        jdbc.execute("INSERT INTO itinerario_segmento(itinerario_id,segmento_id,orden) VALUES (3,2,1)");
        CATALOG_CALLS.clear();
        http.getRestTemplate().setInterceptors(List.of((request, body, execution) -> {
            if (!request.getHeaders().containsKey("Authorization")) request.getHeaders().setBearerAuth(TestJwtConfiguration.token("user-1"));
            return execution.execute(request, body);
        }));
    }

    private List<JsonNode> jsonLines(CapturedOutput output) {
        var lines = new ArrayList<JsonNode>();
        for (String line : output.getAll().split("\\R")) {
            if (!line.startsWith("{")) continue;
            try { lines.add(json.readTree(line)); } catch (Exception notJson) { /* no es un registro */ }
        }
        return lines;
    }
    private org.springframework.http.ResponseEntity<String> post(String key) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        return http.exchange("/api/v1/reservas", HttpMethod.POST,
                new HttpEntity<>("{\"usuarioId\":\"1\",\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}", headers), String.class);
    }

    @Test void consoleOutputIsEcsJsonWithKeyValuesAndMdcAsTopLevelFields(CapturedOutput output) {
        MDC.put("correlationId", "probe-correlation");
        try {
            LoggerFactory.getLogger("observability.probe").atInfo().addKeyValue("event", "probe").addKeyValue("reservationId", "42").log("Registro de prueba");
        } finally { MDC.remove("correlationId"); }
        var probe = jsonLines(output).stream().filter(n -> "Registro de prueba".equals(n.path("message").asText())).findFirst()
                .orElseThrow(() -> new AssertionError("No hay un registro JSON con el mensaje de prueba. Salida: " + output.getAll().substring(Math.max(0, output.getAll().length() - 600))));
        // Medido (Spring Boot 3.5.16): el formato ECS anida los campos con punto ("log":{"level":...}); el MDC y los pares
        // clave-valor de SLF4J salen como campos de primer nivel.
        assertThat(probe.path("@timestamp").asText()).isNotBlank();
        assertThat(probe.at("/log/level").asText()).isEqualTo("INFO");
        assertThat(probe.at("/log/logger").asText()).isEqualTo("observability.probe");
        assertThat(probe.at("/process/thread/name").asText()).isNotBlank();
        assertThat(probe.at("/service/name").asText()).isEqualTo("flight-reservations");
        assertThat(probe.at("/service/environment").asText()).isNotBlank();
        assertThat(probe.at("/service/version").asText()).isNotBlank().doesNotContain("@");
        assertThat(probe.at("/service/node/name").asText()).isNotBlank();
        assertThat(probe.path("event").asText()).as("par clave-valor de SLF4J como campo de primer nivel").isEqualTo("probe");
        assertThat(probe.path("reservationId").asText()).isEqualTo("42");
        assertThat(probe.path("correlationId").asText()).as("MDC como campo de primer nivel").isEqualTo("probe-correlation");
    }

    @Test void aCredentialOrEmailWrittenByMistakeIsRedactedInTheRealOutput(CapturedOutput output) {
        String jwt = TestJwtConfiguration.token("redaction-subject");
        LoggerFactory.getLogger("observability.redaction").atWarn().addKeyValue("event", "probe")
                .addKeyValue("note", "correo ana.perez@example.com").log("Descuido " + jwt);
        assertThat(output.getAll()).doesNotContain(jwt).doesNotContain("ana.perez@example.com").contains("[REDACTED]");
    }

    @Test void serverRequestMetricIsTaggedWithTheRouteTemplateAndNeverWithARawPath() {
        post("obs-key-1");
        http.getForEntity("/api/v1/reservas/987654", String.class);
        http.exchange("/no/such/route/123456", HttpMethod.GET, new HttpEntity<>(null, new HttpHeaders()), String.class);
        var uris = meters.find("http.server.requests").timers().stream().map(t -> t.getId().getTag("uri")).distinct().toList();
        assertThat(uris).contains("/api/v1/reservas");
        assertThat(uris).as("ninguna ruta cruda con un id").noneMatch(u -> u != null && (u.contains("987654") || u.contains("123456")));
        // Etiquetas comunes (docs/19 §4.3).
        var timer = meters.find("http.server.requests").timers().iterator().next();
        assertThat(timer.getId().getTag("application")).isEqualTo("flight-reservations");
        assertThat(timer.getId().getTag("env")).isNotBlank();
    }

    @Test void aWriteLeavesOneAccessLineAndOneBusinessLineWithTheCorrelationOfTheRequestAndOfTheOutboxEvent(CapturedOutput output) {
        var created = post("obs-write-1");
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        String correlation = created.getHeaders().getFirst("X-Request-ID");
        assertThat(correlation).isNotBlank();
        var mine = jsonLines(output).stream().filter(n -> correlation.equals(n.path("correlationId").asText())).toList();
        var access = mine.stream().filter(n -> "http.request".equals(n.path("event").asText())).toList();
        var business = mine.stream().filter(n -> "reservation.created".equals(n.path("event").asText())).toList();
        assertThat(access).as("una línea de acceso por petición, no dos").hasSize(1);
        assertThat(business).hasSize(1);
        assertThat(access.getFirst().at("/http/request/method").asText()).isEqualTo("POST");
        assertThat(access.getFirst().path("route").asText()).isEqualTo("/api/v1/reservas");
        assertThat(access.getFirst().at("/http/response/status_code").asInt()).isEqualTo(201);
        assertThat(access.getFirst().path("duration_ms").isNumber()).isTrue();
        assertThat(access.getFirst().path("actorRef").asText()).hasSize(12).doesNotContain("user-1");
        assertThat(business.getFirst().path("actorRef").asText()).as("el MDC lleva el actor también a application").isEqualTo(access.getFirst().path("actorRef").asText());
        assertThat(business.getFirst().path("reservationId").asText()).isEqualTo("1");
        // El evento del outbox lleva la correlación de la PETICIÓN (antes llevaba el id del propio evento).
        String stored = jdbc.queryForObject("SELECT payload->>'correlationId' FROM outbox_message WHERE destination='EVENT'", String.class);
        assertThat(stored).isEqualTo(correlation);
    }

    @Test void nothingSensitiveEverReachesTheLogsAcrossSuccessAndFailureFlows(CapturedOutput output) {
        String token = TestJwtConfiguration.token("user-1");
        post("canary-1");
        post("canary-1");                                                       // repetición idempotente
        http.getForEntity("/api/v1/reservas/1", String.class);                   // lectura
        http.getForEntity("/api/v1/reservas/999", String.class);                 // 404
        http.exchange("/api/v1/reservas/1", HttpMethod.PUT, new HttpEntity<>("{\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}",
                jsonHeaders("If-Match", "\"99\"")), String.class);              // conflicto de versión
        http.exchange("/api/v1/reservas", HttpMethod.POST, new HttpEntity<>("{no es json", jsonHeaders("Idempotency-Key", "bad")), String.class); // 400
        http.exchange("/api/v1/reservas/1", HttpMethod.GET, new HttpEntity<>(null, bearer("not-a-token")), String.class);                    // 401 inválido
        http.exchange("/api/v1/reservas/1", HttpMethod.DELETE, new HttpEntity<>(null, jsonHeaders("If-Match", "\"1\"")), String.class);       // cancelación
        String all = output.getAll();
        assertThat(all).as("nombre del pasajero").doesNotContain(CANARY_NAME);
        assertThat(all).as("apellido del pasajero").doesNotContain(CANARY_SURNAME);
        assertThat(all).as("el JWT completo").doesNotContain(token).doesNotContain("eyJ");
        assertThat(all).as("el sub del token").doesNotContain("user-1");
        assertThat(all).as("la cabecera Authorization").doesNotContainIgnoringCase("authorization: bearer");
        assertThat(all).as("la clave de idempotencia es del cliente").doesNotContain("canary-1");
    }

    @Test void managementPortServesHealthAndMetricsWithoutATokenAndNothingElse() throws Exception {
        post("obs-management-1");                       // para que exista al menos una métrica de la API
        var client = HttpClient.newHttpClient();
        var prometheus = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + managementPort + "/actuator/prometheus")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(prometheus.statusCode()).isEqualTo(200);
        assertThat(prometheus.body()).contains("application=\"flight-reservations\"").contains("http_server_requests_seconds");
        // Los nombres que usan los tableros y las alertas existen tal como Prometheus los publica (docs/19 §4, §6).
        http.exchange("/api/v1/reservas/1", HttpMethod.GET, new HttpEntity<>(null, bearer("no-es-un-token")), String.class); // fuerza un 401
        String body = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + managementPort + "/actuator/prometheus")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).body();
        assertThat(body).contains("http_server_requests_seconds_bucket{").contains("le=\"4.0\"")
                .contains("reservations_request_stage_seconds_bucket").contains("reservations_events_recorded_total")
                .contains("reservations_security_rejected_total{").contains("reservations_request_catalog_calls_bucket");
        assertThat(client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + managementPort + "/actuator/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
        // Todo lo demás se niega en ese puerto, aunque el endpoint exista.
        int metrics = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + managementPort + "/actuator/metrics")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode();
        assertThat(metrics).isIn(401, 403);
        // En el puerto de la API, /actuator/** sigue exigiendo el scope operations:read.
        int api = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + "/actuator/prometheus")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode();
        assertThat(api).isIn(401, 403, 404);
    }

    @Test void stageAndCatalogMetricsExistAndEveryLabelStaysInItsClosedSet() {
        // Los medidores son del contexto y los acumulan todas las pruebas de la clase: se compara contra el valor previo.
        double recordedBefore = count("reservations.events.recorded", "type", "created");
        double hitsBefore = count("reservations.idempotency.hits", null, null);
        post("obs-cardinality-1");
        post("obs-cardinality-1");
        Set<String> stages = Set.of("reads", "catalog", "write");
        meters.find("reservations.request.stage").timers().forEach(t -> assertThat(stages).contains(t.getId().getTag("stage")));
        assertThat(meters.find("reservations.request.stage").tag("stage", "write").timers()).isNotEmpty();
        assertThat(count("reservations.events.recorded", "type", "created") - recordedBefore).as("una escritura, no dos: la repetición no escribe").isEqualTo(1);
        assertThat(count("reservations.idempotency.hits", null, null) - hitsBefore).isEqualTo(1);
        // Ningún identificador de negocio como etiqueta de ninguna métrica propia.
        meters.getMeters().stream().filter(m -> m.getId().getName().startsWith("reservations."))
                .forEach(m -> m.getId().getTags().forEach(tag -> assertThat(tag.getValue())
                        .as(m.getId().getName() + "." + tag.getKey()).doesNotMatch("[0-9a-f]{8}-[0-9a-f]{4}-.*").hasSizeLessThanOrEqualTo(64)));
    }

    /** O-08 y O-01 de extremo a extremo: el catálogo recibe el id de la petición y la API key no sale NUNCA en la salida, ni con DEBUG del cliente HTTP. */
    @Test void theCatalogReceivesTheRequestIdAndTheApiKeyNeverReachesTheOutputEvenAtDebug(CapturedOutput output) {
        var names = java.util.List.of("org.apache.hc.client5.http.headers", "org.apache.hc.client5.http.wire", "org.apache.hc.client5.http");
        var previous = new java.util.ArrayList<ch.qos.logback.classic.Level>();
        for (String name : names) {
            var logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(name);
            previous.add(logger.getLevel()); logger.setLevel(ch.qos.logback.classic.Level.DEBUG);
        }
        org.springframework.http.ResponseEntity<String> created;
        try {
            var headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON); headers.set("Idempotency-Key", "obs-outbound-1");
            created = http.exchange("/api/v1/reservas", HttpMethod.POST,
                    new HttpEntity<>("{\"usuarioId\":\"1\",\"itinerarioId\":\"3\",\"pasajeroIds\":[\"1\"]}", headers), String.class);
        } finally {
            for (int i = 0; i < names.size(); i++) ((ch.qos.logback.classic.Logger) LoggerFactory.getLogger(names.get(i))).setLevel(previous.get(i));
        }
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        String id = created.getHeaders().getFirst("X-Request-ID");
        assertThat(CATALOG_CALLS).as("el catálogo recibió consultas").isNotEmpty();
        assertThat(CATALOG_CALLS).allSatisfy(call -> assertThat(call.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase("X-Request-ID"))
                .flatMap(e -> e.getValue().stream()).toList()).as("cabecera X-Request-ID recibida por el proveedor").containsExactly(id));
        assertThat(output.getAll()).as("la API key en la salida").doesNotContain(API_KEY);
        assertThat(output.getAll()).as("el cliente HTTP sí escribió sus cabeceras a DEBUG, redactadas").contains("X-API-Key").contains("[REDACTED]");
    }

    /** O-02: Flyway escribe la URL JDBC al INFO; sslpassword= no lo oculta Flyway, lo oculta la última red. */
    @Test void flywayNeverWritesSecretsCarriedByTheJdbcUrlToTheConsole(CapturedOutput output) {
        String schema = "audit_flyway_" + Long.toHexString(System.nanoTime());
        String url = jdbcBase + (jdbcBase.contains("?") ? "&" : "?") + "user=" + jdbcUser + "&password=" + jdbcPassword + "&sslpassword=CANARIO-SSL-PASSWORD&currentSchema=" + schema;
        try {
            org.flywaydb.core.Flyway.configure().dataSource(url, null, null).schemas(schema).defaultSchema(schema).cleanDisabled(false).load().migrate();
        } finally {
            try { org.flywaydb.core.Flyway.configure().dataSource(url, null, null).schemas(schema).cleanDisabled(false).load().clean(); } catch (RuntimeException ignored) { /* limpieza */ }
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
        assertThat(output.getAll()).as("Flyway sí escribió la URL").contains("jdbc:postgresql");
        assertThat(output.getAll()).doesNotContain("CANARIO-SSL-PASSWORD");
    }

    /** O-04: el conflicto de versión es identificable en el registro de acceso, en la métrica de la API y en su contador. */
    @Test void aVersionConflictIsIdentifiableInTheAccessLineInTheApiMetricAndInItsOwnCounter(CapturedOutput output) {
        var created = post("obs-conflict-1");
        String etag = created.getHeaders().getETag();
        var headers = new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON); headers.set("If-Match", etag);
        String update = "{\"itinerarioId\":\"2\",\"pasajeroIds\":[\"1\"]}";
        assertThat(http.exchange("/api/v1/reservas/1", HttpMethod.PUT, new HttpEntity<>(update, headers), String.class).getStatusCode().value()).isEqualTo(200);
        double before = count("reservations.errors", "codigo", "REVISION_DESACTUALIZADA");
        var stale = http.exchange("/api/v1/reservas/1", HttpMethod.PUT, new HttpEntity<>("{\"itinerarioId\":\"1\",\"pasajeroIds\":[\"1\"]}", headers), String.class);
        assertThat(stale.getStatusCode().value()).isEqualTo(409);
        String id = stale.getHeaders().getFirst("X-Request-ID");
        var line = jsonLines(output).stream().filter(n -> id.equals(n.path("correlationId").asText()) && "http.request".equals(n.path("event").asText())).findFirst().orElseThrow();
        assertThat(line.at("/error/code").asText()).isEqualTo("REVISION_DESACTUALIZADA");
        assertThat(line.path("outcome").asText()).isEqualTo("client_error");
        assertThat(count("reservations.errors", "codigo", "REVISION_DESACTUALIZADA") - before).isEqualTo(1);
        assertThat(meters.find("http.server.requests").tag("status", "409").tag("error_code", "REVISION_DESACTUALIZADA").timer()).as("etiqueta error_code en http.server.requests").isNotNull();
    }

    /** O-16: un barrido de lecturas rechazadas del mismo actor no escribe una línea por intento; el contador sí las cuenta todas. */
    @Test void repeatedRejectedReadsFromOneActorWriteOneAccessLineButAreAllCounted(CapturedOutput output) {
        double before = meters.find("http.server.requests").tag("status", "404").timers().stream().mapToDouble(t -> t.count()).sum();
        for (int i = 0; i < 30; i++) http.getForEntity("/api/v1/reservas/777", String.class);
        double counted = meters.find("http.server.requests").tag("status", "404").timers().stream().mapToDouble(t -> t.count()).sum() - before;
        long lines = jsonLines(output).stream().filter(n -> "http.request".equals(n.path("event").asText()) && "/api/v1/reservas/{id}".equals(n.path("route").asText())
                && n.at("/http/response/status_code").asInt() == 404).count();
        assertThat(counted).isEqualTo(30);
        assertThat(lines).as("30 lecturas rechazadas escribieron %d líneas de acceso", lines).isLessThanOrEqualTo(2);
    }

    /**
     * Etapa 21: un pedido con un id CONOCIDO se sigue de punta a punta. El mismo valor queda en la respuesta, en todos los registros del pedido
     * y en el evento del outbox (que es lo que después repone el despachador y el consumidor: RabbitMessagingIT lo comprueba al otro lado del broker).
     */
    @Test void aRequestWithAKnownIdLeavesThatSameValueInEveryRecordAndInTheOutboxEvent(CapturedOutput output) {
        String known = "0b8e1c7a-5d3f-4a8e-9b21-7c6d5e4f3a21";
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON); headers.set("Idempotency-Key", "obs-known-id-1"); headers.set("X-Request-ID", known);
        var created = http.exchange("/api/v1/reservas", HttpMethod.POST,
                new HttpEntity<>("{\"usuarioId\":\"1\",\"itinerarioId\":\"2\",\"pasajeroIds\":[\"1\"]}", headers), String.class);
        assertThat(created.getStatusCode().value()).isEqualTo(201);
        assertThat(created.getHeaders().getFirst("X-Request-ID")).isEqualTo(known);
        var mine = jsonLines(output).stream().filter(n -> known.equals(n.path("correlationId").asText())).toList();
        assertThat(mine.stream().map(n -> n.path("event").asText()).toList()).contains("http.request", "reservation.created");
        assertThat(jdbc.queryForObject("SELECT payload->>'correlationId' FROM outbox_message WHERE destination='EVENT'", String.class)).isEqualTo(known);
        // Un valor ajeno a un UUID no se acepta: se genera otro (sin inyectar nada en el registro).
        headers.set("Idempotency-Key", "obs-known-id-2"); headers.set("X-Request-ID", "{\"event\":\"falso\"}");
        var other = http.exchange("/api/v1/reservas", HttpMethod.POST,
                new HttpEntity<>("{\"usuarioId\":\"1\",\"itinerarioId\":\"2\",\"pasajeroIds\":[\"1\"]}", headers), String.class);
        assertThat(other.getHeaders().getFirst("X-Request-ID")).matches("[0-9a-f-]{36}").isNotEqualTo(known);
        assertThat(output.getAll()).doesNotContain("falso");
    }

    /** Etapa 21: latencia y tasa de error por operación de negocio, con un conjunto cerrado de valores. */
    @Test void theApiMetricIsLabelledByBusinessOperationWithAClosedSetOfValues() {
        var created = post("obs-operation-1");
        http.getForEntity("/api/v1/reservas/1", String.class);
        http.getForEntity("/api/v1/reservas", String.class);
        http.getForEntity("/no/existe/123456", String.class);
        var operations = meters.find("http.server.requests").timers().stream().map(t -> t.getId().getTag("operation")).distinct().toList();
        assertThat(operations).contains("create", "find", "list", "other");
        assertThat(operations).allSatisfy(op -> assertThat(java.util.Set.of("create", "find", "list", "modify", "cancel", "other")).contains(op));
        assertThat(meters.find("http.server.requests").tag("operation", "create").tag("status", "201").timer()).isNotNull();
        assertThat(created.getStatusCode().value()).isEqualTo(201);
    }

    private double count(String name, String tagKey, String tagValue) {
        var search = meters.find(name);
        if (tagKey != null) search = search.tag(tagKey, tagValue);
        var counter = search.counter();
        return counter == null ? 0 : counter.count();
    }
    private HttpHeaders bearer(String token) { var h = new HttpHeaders(); h.setBearerAuth(token); return h; }
    private HttpHeaders jsonHeaders(String name, String value) {
        var h = new HttpHeaders(); h.setContentType(MediaType.APPLICATION_JSON); h.set(name, value); return h;
    }
}
